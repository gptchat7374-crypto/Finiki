package ru.finiki.launcher;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class UpdateService {
    private static final String STATE_FILE = ".finiki/installed-manifest.json";
    private final Gson gson;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public UpdateService(Gson gson) {
        this.gson = gson;
    }

    public UpdatePlan check(String manifestUrl, Path installRoot) throws Exception {
        Manifest manifest = fetchManifest(manifestUrl);
        validateManifest(manifest);

        Path root = installRoot.toAbsolutePath().normalize();
        Manifest previous = readInstalledManifest(root);
        Map<String, FileEntry> previousFiles = index(previous);
        Map<String, FileEntry> targetFiles = index(manifest);

        List<FileEntry> downloads = new ArrayList<>();
        int unchanged = 0;

        for (FileEntry file : manifest.files()) {
            Path destination = safeResolve(root, file.path());
            if (Files.isRegularFile(destination) && sha256(destination).equalsIgnoreCase(file.sha256())) {
                unchanged++;
            } else {
                downloads.add(file);
            }
        }

        List<String> deletions = new ArrayList<>();
        for (String oldPath : previousFiles.keySet()) {
            if (!targetFiles.containsKey(oldPath)) deletions.add(oldPath);
        }

        return new UpdatePlan(manifest, manifestUrl, root, downloads, deletions, unchanged);
    }

    public void apply(UpdatePlan plan, Consumer<String> log) throws Exception {
        Path root = plan.root();
        Path statePath = safeResolve(root, STATE_FILE);
        Path metadataDir = statePath.getParent();
        Files.createDirectories(metadataDir);

        Path staging = metadataDir.resolve("staging-" + UUID.randomUUID());
        Path backup = metadataDir.resolve("backup-" + UUID.randomUUID());
        Files.createDirectories(staging);
        Files.createDirectories(backup);

        List<Path> changedTargets = new ArrayList<>();
        try {
            for (FileEntry file : plan.downloads()) {
                Path staged = safeResolve(staging, file.path());
                Files.createDirectories(staged.getParent());
                log.accept("Загрузка: " + file.path());
                download(resolveUrl(plan.manifestUrl(), file.url()), staged);
                String actualHash = sha256(staged);
                if (!actualHash.equalsIgnoreCase(file.sha256())) {
                    throw new IOException("SHA-256 не совпадает: " + file.path());
                }
            }

            for (FileEntry file : plan.downloads()) {
                Path destination = safeResolve(root, file.path());
                Path staged = safeResolve(staging, file.path());
                Files.createDirectories(destination.getParent());
                if (Files.exists(destination)) {
                    Path backupFile = safeResolve(backup, file.path());
                    Files.createDirectories(backupFile.getParent());
                    Files.move(destination, backupFile, REPLACE_EXISTING);
                }
                Files.move(staged, destination, REPLACE_EXISTING);
                changedTargets.add(destination);
            }

            for (String relative : plan.deletions()) {
                Path oldFile = safeResolve(root, relative);
                if (Files.isRegularFile(oldFile)) {
                    Path backupFile = safeResolve(backup, relative);
                    Files.createDirectories(backupFile.getParent());
                    Files.move(oldFile, backupFile, REPLACE_EXISTING);
                    log.accept("Удалён устаревший файл: " + relative);
                }
            }

            Path stagedState = staging.resolve("installed-manifest.json");
            Files.writeString(stagedState, gson.toJson(plan.manifest()));
            Files.move(stagedState, statePath, REPLACE_EXISTING);
            log.accept("Манифест установленной сборки обновлён.");
        } catch (Exception exception) {
            log.accept("Ошибка. Выполняется откат изменённых файлов.");
            for (Path changed : changedTargets) Files.deleteIfExists(changed);
            restoreBackup(backup, root);
            throw exception;
        } finally {
            deleteTree(staging);
            deleteTree(backup);
        }
    }

    private Manifest fetchManifest(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30)).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
        Manifest manifest = gson.fromJson(response.body(), Manifest.class);
        if (manifest == null) throw new IOException("Пустой манифест.");
        return manifest;
    }

    private void download(String url, Path destination) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5)).GET().build();
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(destination));
        if (response.statusCode() != 200) throw new IOException("Загрузка вернула HTTP " + response.statusCode());
    }

    private String resolveUrl(String manifestUrl, String fileUrl) {
        return URI.create(manifestUrl).resolve(fileUrl).toString();
    }

    private Manifest readInstalledManifest(Path root) {
        Path path = safeResolve(root, STATE_FILE);
        if (!Files.isRegularFile(path)) return new Manifest("0.0.0", "1.20.1", "forge", "", List.of());
        try {
            return gson.fromJson(Files.readString(path), Manifest.class);
        } catch (Exception ignored) {
            return new Manifest("0.0.0", "1.20.1", "forge", "", List.of());
        }
    }

    private void validateManifest(Manifest manifest) throws IOException {
        if (manifest.version() == null || manifest.files() == null) throw new IOException("Манифест неполный.");
        Set<String> paths = new HashSet<>();
        for (FileEntry file : manifest.files()) {
            if (file.path() == null || file.url() == null || file.sha256() == null)
                throw new IOException("В манифесте есть неполная запись файла.");
            safeResolve(Path.of("manifest-root").toAbsolutePath(), file.path());
            if (!file.sha256().matches("(?i)[0-9a-f]{64}")) throw new IOException("Некорректный SHA-256: " + file.path());
            if (!paths.add(file.path().replace('\\', '/'))) throw new IOException("Повтор пути: " + file.path());
            if (file.url().startsWith("http://") || file.url().startsWith("https://")) {
                URI.create(file.url());
            }
        }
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
        Path result = base.resolve(relative).normalize();
        if (!result.startsWith(base)) throw new IllegalArgumentException("Недопустимый путь: " + relative);
        return result;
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

    public record Manifest(String version, String minecraft, String loader, String forge, List<FileEntry> files) {}
    public record FileEntry(String path, String url, String sha256) {}
    public record UpdatePlan(Manifest manifest, String manifestUrl, Path root,
                             List<FileEntry> downloads, List<String> deletions, int unchanged) {
        public boolean hasChanges() {
            return !downloads.isEmpty() || !deletions.isEmpty();
        }
    }
}
