package ru.finiki.launcher;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class UpdateService {
    private static final String STATE_FILE = ".finiki/installed-manifest.json";
    private final Gson gson;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public UpdateService(Gson gson) { this.gson = gson; }

    public UpdatePlan check(String manifestUrl, Path installRoot) throws Exception {
        return check(manifestUrl, installRoot, "", false);
    }

    public UpdatePlan check(String manifestUrl, Path installRoot, String publicKeyBase64) throws Exception {
        return check(manifestUrl, installRoot, publicKeyBase64, false);
    }

    public UpdatePlan check(String manifestUrl, Path installRoot, String publicKeyBase64, boolean allowUnsignedManifest) throws Exception {
        URI manifestUri = URI.create(manifestUrl);
        if (!"https".equalsIgnoreCase(manifestUri.getScheme()) || manifestUri.getUserInfo() != null || manifestUri.getFragment() != null) {
            throw new IOException("Манифест должен иметь HTTPS-адрес без логина, пароля и фрагмента.");
        }
        Manifest manifest = fetchManifest(manifestUrl);
        validateManifest(manifest);
        verifySignature(manifest, publicKeyBase64, allowUnsignedManifest);
        Path root = installRoot.toAbsolutePath().normalize();
        Manifest previous = readInstalledManifest(root);
        Map<String, FileEntry> previousFiles = Map.of();
        if (previous != null && previous.signature() != null && !previous.signature().isBlank()) {
            try {
                verifySignature(previous, publicKeyBase64, false);
                previousFiles = index(previous);
            } catch (Exception ignored) {
                // Неподписанный или изменённый локальный манифест не может разрешать удаление файлов.
            }
        }
        Map<String, FileEntry> targetFiles = index(manifest);
        List<FileEntry> downloads = new ArrayList<>();
        int unchanged = 0;

        for (FileEntry file : manifest.files()) {
            Path destination = safeResolve(root, file.path());
            rejectSymlinkParents(root, destination);
            if (Files.isRegularFile(destination) && sha256(destination).equalsIgnoreCase(file.sha256())) unchanged++;
            else downloads.add(file);
        }

        List<String> deletions = new ArrayList<>();
        for (String oldPath : previousFiles.keySet()) {
            if (!targetFiles.containsKey(oldPath)) deletions.add(oldPath);
        }
        return new UpdatePlan(manifest, manifestUrl, root, downloads, deletions, unchanged);
    }

    public void apply(UpdatePlan plan, Consumer<String> log) throws Exception {
        Path root = plan.root().toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path statePath = safeResolve(root, STATE_FILE);
        Path metadataDir = statePath.getParent();
        Files.createDirectories(metadataDir);
        Path staging = metadataDir.resolve("staging-" + UUID.randomUUID());
        Path backup = metadataDir.resolve("backup-" + UUID.randomUUID());
        Files.createDirectories(staging);
        Files.createDirectories(backup);
        List<Path> createdOrReplaced = new ArrayList<>();
        boolean stateBackedUp = false;
        try {
            int configCopies = backupExistingConfigs(root, plan.downloads(), metadataDir);
            if (configCopies > 0) log.accept("Сохранено резервных копий конфигов: " + configCopies);
            for (FileEntry file : plan.downloads()) {
                Path staged = safeResolve(staging, file.path());
                Files.createDirectories(staged.getParent());
                log.accept("Загрузка: " + file.path());
                download(resolveUrl(plan.manifestUrl(), file.url()), staged);
                if (!sha256(staged).equalsIgnoreCase(file.sha256())) {
                    throw new IOException("Контрольная сумма SHA-256 не совпадает: " + file.path());
                }
            }

            for (FileEntry file : plan.downloads()) {
                Path destination = safeResolve(root, file.path());
                rejectSymlinkParents(root, destination);
                Path staged = safeResolve(staging, file.path());
                Files.createDirectories(destination.getParent());
                if (Files.exists(destination)) moveToBackup(root, destination, backup, file.path());
                Files.move(staged, destination, REPLACE_EXISTING);
                createdOrReplaced.add(destination);
            }

            for (String relative : plan.deletions()) {
                Path oldFile = safeResolve(root, relative);
                rejectSymlinkParents(root, oldFile);
                if (Files.isRegularFile(oldFile)) {
                    moveToBackup(root, oldFile, backup, relative);
                    log.accept("Убран устаревший управляемый файл: " + relative);
                }
            }

            if (Files.exists(statePath)) {
                Path backupState = safeResolve(backup, STATE_FILE);
                Files.createDirectories(backupState.getParent());
                Files.move(statePath, backupState, REPLACE_EXISTING);
                stateBackedUp = true;
            }
            Path stagedState = staging.resolve("installed-manifest.json");
            Files.writeString(stagedState, gson.toJson(plan.manifest()));
            Files.move(stagedState, statePath, REPLACE_EXISTING);
            log.accept("Манифест установленной сборки обновлён.");
        } catch (Exception exception) {
            log.accept("Ошибка обновления. Возвращаем прежние файлы.");
            for (Path changed : createdOrReplaced) Files.deleteIfExists(changed);
            if (stateBackedUp) Files.deleteIfExists(statePath);
            restoreBackup(backup, root);
            throw exception;
        } finally {
            deleteTree(staging);
            deleteTree(backup);
        }
    }

    private int backupExistingConfigs(Path root, List<FileEntry> downloads, Path metadataDir) throws IOException {
        Path historyRoot = metadataDir.resolve("config-backups").resolve(
                java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                        + "-" + UUID.randomUUID().toString().substring(0, 8));
        int copied = 0;
        for (FileEntry file : downloads) {
            String relative = file.path().replace('\\', '/');
            if (!relative.startsWith("config/")) continue;
            Path source = safeResolve(root, relative);
            rejectSymlinkParents(root, source);
            if (!Files.isRegularFile(source)) continue;
            Path backup = safeResolve(historyRoot, relative);
            Files.createDirectories(backup.getParent());
            Files.copy(source, backup, StandardCopyOption.COPY_ATTRIBUTES);
            copied++;
        }
        if (copied == 0) deleteTree(historyRoot);
        pruneConfigBackups(metadataDir.resolve("config-backups"), 5);
        return copied;
    }

    private void pruneConfigBackups(Path root, int keep) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var stream = Files.list(root)) {
            List<Path> backups = stream.filter(Files::isDirectory)
                    .sorted(Comparator.comparingLong((Path path) -> path.toFile().lastModified()).reversed())
                    .toList();
            for (Path obsolete : backups.stream().skip(keep).toList()) deleteTree(obsolete);
        }
    }

    private void moveToBackup(Path root, Path source, Path backup, String relative) throws IOException {
        Path backupFile = safeResolve(backup, relative);
        Files.createDirectories(backupFile.getParent());
        Files.move(source, backupFile, REPLACE_EXISTING);
    }

    private Manifest fetchManifest(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30)).header("Accept", "application/json").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (!"https".equalsIgnoreCase(response.uri().getScheme())) throw new IOException("Перенаправление манифеста на незащищённый HTTP запрещено.");
        if (response.statusCode() != 200) throw new IOException("Манифест вернул HTTP " + response.statusCode());
        Manifest manifest = gson.fromJson(response.body(), Manifest.class);
        if (manifest == null) throw new IOException("Манифест пуст.");
        return manifest;
    }

    private void download(String url, Path destination) throws Exception {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new IOException("Файлы сборки должны загружаться по HTTPS.");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(10)).GET().build();
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(destination));
        if (!"https".equalsIgnoreCase(response.uri().getScheme())) throw new IOException("Перенаправление файла на незащищённый HTTP запрещено.");
        if (response.statusCode() != 200) throw new IOException("Файл вернул HTTP " + response.statusCode());
    }

    private String resolveUrl(String manifestUrl, String fileUrl) throws IOException {
        URI base = URI.create(manifestUrl);
        URI resolved = base.resolve(fileUrl);
        if (!"https".equalsIgnoreCase(resolved.getScheme())) throw new IOException("В манифесте обнаружен небезопасный URL.");
        return resolved.toString();
    }

    private Manifest readInstalledManifest(Path root) {
        Path path = safeResolve(root, STATE_FILE);
        if (!Files.isRegularFile(path)) return new Manifest("0.0.0", "1.20.1", "forge", "", List.of(), "");
        try {
            Manifest manifest = gson.fromJson(Files.readString(path), Manifest.class);
            return manifest == null ? new Manifest("0.0.0", "1.20.1", "forge", "", List.of(), "") : manifest;
        } catch (Exception ignored) {
            return new Manifest("0.0.0", "1.20.1", "forge", "", List.of(), "");
        }
    }

    private void validateManifest(Manifest manifest) throws IOException {
        if (manifest.version() == null || manifest.version().isBlank() || manifest.files() == null)
            throw new IOException("Манифест неполный.");
        if (!"1.20.1".equals(manifest.minecraft()) || !"forge".equalsIgnoreCase(manifest.loader()))
            throw new IOException("Манифест должен описывать Minecraft 1.20.1 и Forge.");
        if (manifest.forge() == null || !manifest.forge().matches("\\d+\\.\\d+(?:\\.\\d+)*"))
            throw new IOException("В манифесте указана некорректная версия Forge.");
        Set<String> paths = new HashSet<>();
        for (FileEntry file : manifest.files()) {
            if (file.path() == null || file.url() == null || file.sha256() == null)
                throw new IOException("В манифесте есть неполная запись файла.");
            String normalized = file.path().replace('\\', '/');
            Path relativePath = Path.of(normalized);
            boolean badSegment = java.util.stream.StreamSupport.stream(relativePath.spliterator(), false)
                    .anyMatch(segment -> segment.toString().equals("..") || segment.toString().equals("."));
            if (normalized.isBlank() || normalized.startsWith("/") || normalized.matches("^[A-Za-z]:.*")
                    || normalized.contains(":") || badSegment || normalized.equalsIgnoreCase(STATE_FILE)
                    || normalized.toLowerCase(java.util.Locale.ROOT).startsWith(".finiki/")) {
                throw new IOException("Недопустимый путь в манифесте: " + file.path());
            }
            safeResolve(Path.of("manifest-root").toAbsolutePath(), normalized);
            if (!file.sha256().matches("(?i)[0-9a-f]{64}")) throw new IOException("Некорректный SHA-256: " + file.path());
            if (!paths.add(normalized.toLowerCase(java.util.Locale.ROOT))) throw new IOException("Повтор пути в манифесте (без учёта регистра): " + file.path());
            URI fileUri = URI.create(file.url());
            if (fileUri.getUserInfo() != null || fileUri.getFragment() != null)
                throw new IOException("URL файла не должен содержать логин, пароль или фрагмент: " + file.path());
        }
    }

    private void verifySignature(Manifest manifest, String publicKeyBase64, boolean allowUnsignedManifest) throws Exception {
        String signatureValue = manifest.signature() == null ? "" : manifest.signature().trim();
        String keyValue = publicKeyBase64 == null ? "" : publicKeyBase64.trim();
        if (signatureValue.isBlank()) {
            if (!allowUnsignedManifest) throw new IOException("Манифест не подписан. Обновление остановлено. Для рабочего сервера обязательна подпись Ed25519.");
            return;
        }
        if (keyValue.isBlank()) throw new IOException("Манифест подписан, но публичный ключ проверки не задан в настройках.");
        byte[] keyBytes;
        byte[] signatureBytes;
        try {
            keyBytes = Base64.getDecoder().decode(keyValue);
            signatureBytes = Base64.getDecoder().decode(signatureValue);
        } catch (IllegalArgumentException error) {
            throw new IOException("Публичный ключ или подпись манифеста имеют неверный Base64 формат.", error);
        }
        var publicKey = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(keyBytes));
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(publicKey);
        verifier.update(signaturePayload(manifest).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if (!verifier.verify(signatureBytes)) throw new IOException("Подпись манифеста неверна. Обновление остановлено.");
    }

    private String signaturePayload(Manifest manifest) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("version", manifest.version());
        payload.put("minecraft", manifest.minecraft());
        payload.put("loader", manifest.loader());
        payload.put("forge", manifest.forge());
        payload.put("files", manifest.files());
        return gson.toJson(payload);
    }

    private Map<String, FileEntry> index(Manifest manifest) {
        Map<String, FileEntry> result = new LinkedHashMap<>();
        if (manifest != null && manifest.files() != null) {
            for (FileEntry file : manifest.files()) result.put(file.path().replace('\\', '/'), file);
        }
        return result;
    }

    private Path safeResolve(Path root, String relative) {
        Path base = root.toAbsolutePath().normalize();
        Path supplied = Path.of(relative);
        if (supplied.isAbsolute()) throw new IllegalArgumentException("Абсолютный путь запрещён: " + relative);
        Path result = base.resolve(supplied).normalize();
        if (!result.startsWith(base)) throw new IllegalArgumentException("Недопустимый путь: " + relative);
        return result;
    }

    private void rejectSymlinkParents(Path root, Path destination) throws IOException {
        if (Files.isSymbolicLink(root)) throw new IOException("Корневая папка клиента является символической ссылкой.");
        Path current = root;
        Path relative = root.relativize(destination);
        for (Path segment : relative) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) throw new IOException("Обновление остановлено: обнаружена символическая ссылка " + current);
        }
    }

    private String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private void restoreBackup(Path backup, Path root) throws IOException {
        if (!Files.exists(backup)) return;
        try (var stream = Files.walk(backup)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                Path relative = backup.relativize(file);
                Path destination = safeResolve(root, relative.toString());
                Files.createDirectories(destination.getParent());
                Files.move(file, destination, REPLACE_EXISTING);
            }
        }
    }

    private void deleteTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var stream = Files.walk(path)) {
            for (Path item : stream.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(item);
        }
    }

    public record Manifest(String version, String minecraft, String loader, String forge, List<FileEntry> files, String signature) { }
    public record FileEntry(String path, String url, String sha256, boolean required) { }
    public record UpdatePlan(Manifest manifest, String manifestUrl, Path root,
                             List<FileEntry> downloads, List<String> deletions, int unchanged) {
        public boolean hasChanges() { return !downloads.isEmpty() || !deletions.isEmpty(); }
    }
}
