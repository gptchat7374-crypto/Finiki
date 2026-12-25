package ru.finiki.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class ForgeClientService {
    private static final String MINECRAFT_VERSION = "1.20.1";
    private static final String MAVEN_METADATA = "https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml";
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    public String latestForgeVersion() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(MAVEN_METADATA)).GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (!"https".equalsIgnoreCase(response.uri().getScheme())) throw new IOException("Перенаправление метаданных Forge на HTTP запрещено.");
        if (response.statusCode() != 200) throw new IOException("Не удалось получить список версий Forge: HTTP " + response.statusCode());
        Matcher matcher = Pattern.compile("<version>1\\.20\\.1-([0-9.]+)</version>").matcher(response.body());
        List<String> versions = new ArrayList<>();
        while (matcher.find()) versions.add(matcher.group(1));
        if (versions.isEmpty()) throw new IOException("В Maven не найдены сборки Forge для Minecraft 1.20.1.");
        return versions.stream().max(this::compareVersions).orElseThrow();
    }

    public String findInstalledForge(Path gameRoot) throws IOException {
        return findInstalledForge(gameRoot, "");
    }

    public String findInstalledForge(Path gameRoot, String requestedVersion) throws IOException {
        Path versions = gameRoot.resolve("versions");
        if (!Files.isDirectory(versions)) return null;
        try (Stream<Path> entries = Files.list(versions)) {
            return entries.filter(Files::isDirectory)
                    .map(path -> path.getFileName().toString())
                    .filter(id -> forgeVersionFromId(id) != null)
                    .filter(id -> requestedVersion == null || requestedVersion.isBlank()
                            || requestedVersion.equals(forgeVersionFromId(id)))
                    .filter(id -> Files.isRegularFile(versions.resolve(id).resolve(id + ".json")))
                    .sorted((left, right) -> compareVersions(forgeVersionFromId(right), forgeVersionFromId(left)))
                    .findFirst().orElse(null);
        }
    }

    public String installClient(Path gameRoot, Consumer<String> progress) throws Exception {
        return installClient(gameRoot, "", progress);
    }

    public String installClient(Path gameRoot, String requestedVersion, Consumer<String> progress) throws Exception {
        Files.createDirectories(gameRoot);
        String forgeVersion = requestedVersion == null || requestedVersion.isBlank()
                ? latestForgeVersion() : requestedVersion.trim();
        if (!forgeVersion.matches("\\d+\\.\\d+(?:\\.\\d+)*")) {
            throw new IOException("Версия Forge должна иметь вид 47.4.32.");
        }
        String coordinate = MINECRAFT_VERSION + "-" + forgeVersion;
        String installerUrl = "https://maven.minecraftforge.net/net/minecraftforge/forge/" + coordinate
                + "/forge-" + coordinate + "-installer.jar";
        Path cache = Path.of(System.getenv().getOrDefault("APPDATA", System.getProperty("user.home")),
                "FINIKI", "cache");
        Files.createDirectories(cache);
        Path installer = cache.resolve("forge-" + coordinate + "-installer.jar");
        URI installerUri = URI.create(installerUrl);
        String installerSha1 = fetchSha1(URI.create(installerUrl + ".sha1"));
        if (!Files.isRegularFile(installer) || Files.size(installer) < 1_000_000
                || !sha1(installer).equalsIgnoreCase(installerSha1)) {
            progress.accept("Загрузка и проверка официального установщика Forge " + forgeVersion + "…");
            ensureVerifiedDownload(installerUri, installer, installerSha1, -1L, "Установщик Forge");
            if (Files.size(installer) < 1_000_000) {
                Files.deleteIfExists(installer);
                throw new IOException("Официальный установщик Forge имеет неожиданно малый размер.");
            }
        }

        progress.accept("Установка Minecraft 1.20.1 и Forge " + forgeVersion + "…");
        Path java = javaExecutable(false);
        Path installLog = cache.resolve("forge-install.log");
        List<String> command = List.of(java.toString(), "-Djava.awt.headless=true", "-jar", installer.toString(),
                "--installClient", gameRoot.toAbsolutePath().toString());
        Process process = new ProcessBuilder(command)
                .directory(gameRoot.toFile())
                .redirectErrorStream(true)
                .redirectOutput(installLog.toFile())
                .start();
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            String details = Files.isRegularFile(installLog) ? Files.readString(installLog) : "Журнал установки отсутствует.";
            throw new IOException("Установщик Forge завершился с кодом " + exitCode + ".\n" + tail(details, 3000));
        }
        String installed = findInstalledForge(gameRoot, forgeVersion);
        if (installed == null) {
            String details = Files.isRegularFile(installLog) ? Files.readString(installLog) : "";
            throw new IOException("Установка завершилась, но профиль Forge не найден.\n" + tail(details, 2500));
        }
        progress.accept("Forge установлен: " + installed);
        return installed;
    }

    public Process launch(Path gameRoot, String versionId, MicrosoftAuthService.MinecraftAccount account,
                          String microsoftClientId, int memoryGb, String resolution, boolean fullscreen,
                          Consumer<String> progress) throws Exception {
        if (account == null) throw new IOException("Сначала войди через аккаунт Microsoft с Minecraft: Java Edition.");
        Path versionFile = gameRoot.resolve("versions").resolve(versionId).resolve(versionId + ".json");
        if (!Files.isRegularFile(versionFile)) throw new IOException("Профиль Forge не найден. Установи Forge перед запуском.");
        JsonObject forge = JsonParser.parseString(Files.readString(versionFile)).getAsJsonObject();
        String parentId = forge.has("inheritsFrom") ? forge.get("inheritsFrom").getAsString() : MINECRAFT_VERSION;
        if (!MINECRAFT_VERSION.equals(parentId)) {
            throw new IOException("Профиль Forge относится к Minecraft " + parentId + ", ожидалась версия " + MINECRAFT_VERSION + ".");
        }
        JsonObject parent = ensureVanillaFiles(gameRoot, progress);
        String baseVersion = parentId;
        JsonObject officialAssetIndex = parent.has("assetIndex") && parent.get("assetIndex").isJsonObject()
                ? parent.getAsJsonObject("assetIndex") : null;
        String assetsIndex = stringValue(officialAssetIndex, "id");
        if (!assetsIndex.matches("[A-Za-z0-9._-]{1,80}"))
            throw new IOException("В официальном профиле Minecraft отсутствует корректный индекс ресурсов.");
        Path clientJar = gameRoot.resolve("versions").resolve(baseVersion).resolve(baseVersion + ".jar");
        if (!Files.isRegularFile(clientJar)) throw new IOException("Клиентский JAR Minecraft не найден после подготовки: " + clientJar);
        Path assetIndexFile = gameRoot.resolve("assets").resolve("indexes").resolve(assetsIndex + ".json");
        ensureAssets(gameRoot, parent, assetIndexFile, progress);

        Path natives = gameRoot.resolve(".finiki").resolve("natives").resolve(versionId);
        Files.createDirectories(natives);
        Set<Path> classpath = new LinkedHashSet<>();
        JsonArray libraries = mergedLibraries(forge, parent);
        for (JsonElement element : libraries) {
            if (!element.isJsonObject()) continue;
            JsonObject library = element.getAsJsonObject();
            if (!rulesAllow(library)) continue;
            JsonObject downloads = library.has("downloads") && library.get("downloads").isJsonObject()
                    ? library.getAsJsonObject("downloads") : new JsonObject();
            if (downloads.has("artifact")) {
                JsonObject artifact = downloads.getAsJsonObject("artifact");
                Path jar = libraryPath(gameRoot, artifact);
                ensureLibrary(jar, artifact);
                classpath.add(jar);
            }
            extractNative(gameRoot, library, natives);
        }
        classpath.add(clientJar);
        String classpathText = classpath.stream().filter(Files::isRegularFile)
                .map(path -> path.toAbsolutePath().toString())
                .reduce((a, b) -> a + System.getProperty("path.separator") + b).orElse("");
        if (classpathText.isBlank()) throw new IOException("Не удалось собрать classpath Minecraft.");

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("${auth_player_name}", account.username());
        placeholders.put("${version_name}", versionId);
        placeholders.put("${game_directory}", gameRoot.toAbsolutePath().toString());
        placeholders.put("${assets_root}", gameRoot.resolve("assets").toAbsolutePath().toString());
        placeholders.put("${assets_index_name}", assetsIndex);
        placeholders.put("${game_assets}", assetsIndex);
        placeholders.put("${auth_uuid}", account.uuid().replace("-", ""));
        placeholders.put("${auth_access_token}", account.accessToken());
        placeholders.put("${auth_session}", account.accessToken());
        placeholders.put("${user_type}", "msa");
        placeholders.put("${version_type}", "release");
        placeholders.put("${clientid}", microsoftClientId == null ? "" : microsoftClientId);
        placeholders.put("${user_properties}", "{}");
        placeholders.put("${auth_xuid}", account.xuid());
        placeholders.put("${natives_directory}", natives.toAbsolutePath().toString());
        placeholders.put("${library_directory}", gameRoot.resolve("libraries").toAbsolutePath().toString());
        placeholders.put("${classpath}", classpathText);
        placeholders.put("${classpath_separator}", System.getProperty("path.separator"));
        placeholders.put("${launcher_name}", "FINIKI Launcher");
        placeholders.put("${launcher_version}", "1.0.4");
        String selectedResolution = resolution == null ? "Автоматически" : resolution;
        String[] resolutionParts = selectedResolution.replace(" ", "").split("×");
        placeholders.put("${resolution_width}", resolutionParts.length == 2 ? resolutionParts[0] : "854");
        placeholders.put("${resolution_height}", resolutionParts.length == 2 ? resolutionParts[1] : "480");
        String loggingPath = ensureLoggingConfiguration(gameRoot, parent, progress);
        if (!loggingPath.isBlank()) placeholders.put("${path}", loggingPath);

        List<String> command = new ArrayList<>();
        command.add(javaExecutable(true).toString());
        List<String> jvm = new ArrayList<>();
        if (parent != null) jvm.addAll(arguments(parent, "jvm", placeholders));
        jvm.addAll(arguments(forge, "jvm", placeholders));
        String loggingArgument = loggingArgument(parent);
        if (!loggingArgument.isBlank() && !loggingPath.isBlank()) jvm.add(replace(loggingArgument, placeholders));
        command.addAll(jvm);
        if (jvm.stream().noneMatch(value -> value.startsWith("-Xmx"))) command.add("-Xmx" + Math.max(2, Math.min(16, memoryGb)) + "G");
        if (jvm.stream().noneMatch(value -> value.startsWith("-Xms"))) command.add("-Xms1G");
        if (jvm.stream().noneMatch(value -> value.startsWith("-Djava.library.path=")))
            command.add("-Djava.library.path=" + natives.toAbsolutePath());
        if (jvm.stream().noneMatch(value -> value.equals("-cp") || value.equals("-classpath") || value.equals("--class-path"))) {
            command.add("-cp");
            command.add(classpathText);
        }

        String mainClass = forge.has("mainClass") ? forge.get("mainClass").getAsString()
                : parent != null && parent.has("mainClass") ? parent.get("mainClass").getAsString() : "net.minecraft.client.main.Main";
        command.add(mainClass);
        List<String> game = new ArrayList<>();
        if (parent != null) game.addAll(arguments(parent, "game", placeholders));
        game.addAll(arguments(forge, "game", placeholders));
        if (game.isEmpty()) {
            String legacy = forge.has("minecraftArguments") ? forge.get("minecraftArguments").getAsString()
                    : parent != null && parent.has("minecraftArguments") ? parent.get("minecraftArguments").getAsString() : "";
            for (String token : legacy.split("\\s+")) if (!token.isBlank()) game.add(replace(token, placeholders));
        }
        command.addAll(game);
        if (!selectedResolution.equals("Автоматически")) {
            String[] dimensions = selectedResolution.replace(" ", "").split("×");
            if (dimensions.length == 2 && !game.contains("--width")) {
                command.add("--width"); command.add(dimensions[0]);
                command.add("--height"); command.add(dimensions[1]);
            }
        }
        if (fullscreen && !game.contains("--fullscreen")) command.add("--fullscreen");
        if (command.stream().anyMatch(value -> value.contains("${"))) {
            throw new IOException("Профиль Forge содержит неподдержанный параметр запуска: "
                    + command.stream().filter(value -> value.contains("${")).findFirst().orElse("unknown"));
        }

        Path logs = gameRoot.resolve("logs");
        Files.createDirectories(logs);
        Path launchLog = logs.resolve("finiki-launcher.log");
        progress.accept("Запускаем Minecraft " + baseVersion + " через " + versionId + "…");
        Process process = new ProcessBuilder(command)
                .directory(gameRoot.toFile())
                .redirectErrorStream(true)
                .redirectOutput(launchLog.toFile())
                .start();
        return process;
    }


    private JsonObject ensureVanillaFiles(Path gameRoot, Consumer<String> progress) throws Exception {
        URI manifestUri = URI.create("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json");
        JsonObject manifest = fetchJson(manifestUri);
        JsonArray versions = manifest.getAsJsonArray("versions");
        JsonObject selected = null;
        for (JsonElement element : versions) {
            if (element.isJsonObject() && element.getAsJsonObject().has("id")
                    && MINECRAFT_VERSION.equals(element.getAsJsonObject().get("id").getAsString())) {
                selected = element.getAsJsonObject();
                break;
            }
        }
        if (selected == null) throw new IOException("Официальный список Mojang не содержит Minecraft " + MINECRAFT_VERSION + ".");

        Path versionDirectory = gameRoot.resolve("versions").resolve(MINECRAFT_VERSION);
        Path versionJson = versionDirectory.resolve(MINECRAFT_VERSION + ".json");
        Files.createDirectories(versionDirectory);
        progress.accept("Проверяем официальный профиль Minecraft " + MINECRAFT_VERSION + "…");
        String versionJsonSha1 = stringValue(selected, "sha1");
        if (!versionJsonSha1.matches("(?i)[0-9a-f]{40}"))
            throw new IOException("В официальном манифесте Mojang отсутствует корректная SHA-1 профиля Minecraft.");
        ensureVerifiedDownload(URI.create(selected.get("url").getAsString()), versionJson,
                versionJsonSha1, -1L, "JSON-профиль Minecraft");
        JsonObject vanilla = JsonParser.parseString(Files.readString(versionJson, StandardCharsets.UTF_8)).getAsJsonObject();
        if (!MINECRAFT_VERSION.equals(stringValue(vanilla, "id"))) {
            Files.deleteIfExists(versionJson);
            throw new IOException("Официальный JSON-профиль не соответствует Minecraft " + MINECRAFT_VERSION + ".");
        }

        JsonObject downloads = vanilla.getAsJsonObject("downloads");
        if (downloads == null || !downloads.has("client")) throw new IOException("В профиле Mojang отсутствует клиентский JAR.");
        JsonObject client = downloads.getAsJsonObject("client");
        String clientSha1 = stringValue(client, "sha1");
        if (!clientSha1.matches("(?i)[0-9a-f]{40}"))
            throw new IOException("В официальном профиле Minecraft отсутствует корректная SHA-1 клиентского JAR.");
        Path clientJar = versionDirectory.resolve(MINECRAFT_VERSION + ".jar");
        ensureVerifiedDownload(URI.create(client.get("url").getAsString()), clientJar,
                clientSha1, longValue(client, "size"), "Клиентский JAR Minecraft");
        return vanilla;
    }

    private void ensureAssets(Path gameRoot, JsonObject vanilla, Path indexFile, Consumer<String> progress) throws Exception {
        JsonObject assetIndex = vanilla.getAsJsonObject("assetIndex");
        if (assetIndex == null || !assetIndex.has("url") || !assetIndex.has("id"))
            throw new IOException("Официальный профиль Minecraft не содержит assetIndex.");
        String indexSha1 = stringValue(assetIndex, "sha1");
        if (!indexSha1.matches("(?i)[0-9a-f]{40}"))
            throw new IOException("В официальном профиле Minecraft отсутствует корректная SHA-1 индекса ресурсов.");
        ensureVerifiedDownload(URI.create(assetIndex.get("url").getAsString()), indexFile,
                indexSha1, longValue(assetIndex, "size"), "Индекс ресурсов Minecraft");
        JsonObject index = JsonParser.parseString(Files.readString(indexFile)).getAsJsonObject();
        JsonObject objects = index.getAsJsonObject("objects");
        if (objects == null) throw new IOException("Индекс ресурсов Minecraft повреждён: отсутствует objects.");

        List<CompletableFuture<Void>> pending = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(8, runnable -> {
            Thread thread = new Thread(runnable, "FINIKI-Asset-Download");
            thread.setDaemon(true);
            return thread;
        });
        AtomicInteger completed = new AtomicInteger();
        int total = objects.size();
        try {
            for (Map.Entry<String, JsonElement> entry : objects.entrySet()) {
                JsonObject object = entry.getValue().getAsJsonObject();
                String hash = stringValue(object, "hash").toLowerCase(Locale.ROOT);
                if (!hash.matches("[0-9a-f]{40}")) throw new IOException("Некорректный SHA-1 ресурса Minecraft: " + entry.getKey());
                Path destination = gameRoot.resolve("assets").resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
                if (Files.isRegularFile(destination) && sha1(destination).equalsIgnoreCase(hash)) {
                    completed.incrementAndGet();
                    continue;
                }
                URI source = URI.create("https://resources.download.minecraft.net/" + hash.substring(0, 2) + "/" + hash);
                pending.add(CompletableFuture.runAsync(() -> {
                    try {
                        ensureVerifiedDownload(source, destination, hash, longValue(object, "size"), "Ресурс Minecraft");
                        int done = completed.incrementAndGet();
                        if (done == 1 || done == total || done % 100 == 0) {
                            progress.accept("Ресурсы Minecraft: " + done + "/" + total);
                        }
                    } catch (Exception error) {
                        throw new java.util.concurrent.CompletionException(error);
                    }
                }, pool));
            }
            CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).join();
        } catch (java.util.concurrent.CompletionException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception exception) throw exception;
            throw error;
        } finally {
            pool.shutdownNow();
        }
        progress.accept("Ресурсы Minecraft подготовлены: " + total + ".");
    }

    private String ensureLoggingConfiguration(Path gameRoot, JsonObject vanilla, Consumer<String> progress) throws Exception {
        if (!vanilla.has("logging") || !vanilla.get("logging").isJsonObject()) return "";
        JsonObject logging = vanilla.getAsJsonObject("logging");
        if (!logging.has("client") || !logging.get("client").isJsonObject()) return "";
        JsonObject client = logging.getAsJsonObject("client");
        if (!client.has("file") || !client.get("file").isJsonObject()) return "";
        JsonObject file = client.getAsJsonObject("file");
        String id = stringValue(file, "id");
        String url = stringValue(file, "url");
        if (id.isBlank() || url.isBlank()) return "";
        Path target = gameRoot.resolve("assets").resolve("log_configs").resolve(Path.of(id).getFileName().toString());
        progress.accept("Подготавливаем конфигурацию журнала Minecraft…");
        ensureVerifiedDownload(URI.create(url), target, stringValue(file, "sha1"), longValue(file, "size"), "Конфигурация журнала Minecraft");
        return target.toAbsolutePath().toString();
    }

    private String loggingArgument(JsonObject vanilla) {
        if (vanilla == null || !vanilla.has("logging") || !vanilla.get("logging").isJsonObject()) return "";
        JsonObject logging = vanilla.getAsJsonObject("logging");
        if (!logging.has("client") || !logging.get("client").isJsonObject()) return "";
        JsonObject client = logging.getAsJsonObject("client");
        return stringValue(client, "argument");
    }

    private JsonObject fetchJson(URI uri) throws Exception {
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new IOException("Официальные метаданные Minecraft должны загружаться по HTTPS.");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(java.time.Duration.ofSeconds(45)).GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (!"https".equalsIgnoreCase(response.uri().getScheme())) throw new IOException("Перенаправление метаданных Minecraft на HTTP запрещено.");
        if (response.statusCode() != 200) throw new IOException("Не удалось получить метаданные Minecraft: HTTP " + response.statusCode());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private String fetchSha1(URI uri) throws Exception {
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new IOException("Контрольная сумма Forge должна загружаться по HTTPS.");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(java.time.Duration.ofSeconds(30)).GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.US_ASCII));
        if (!"https".equalsIgnoreCase(response.uri().getScheme()) || response.statusCode() != 200)
            throw new IOException("Не удалось получить контрольную сумму официального установщика Forge (HTTP " + response.statusCode() + ").");
        Matcher matcher = Pattern.compile("(?i)\\b([0-9a-f]{40})\\b").matcher(response.body());
        if (!matcher.find()) throw new IOException("Maven Forge вернул некорректную SHA-1 контрольную сумму.");
        return matcher.group(1).toLowerCase(Locale.ROOT);
    }

    private void ensureVerifiedDownload(URI source, Path destination, String expectedSha1,
                                        long expectedSize, String description) throws Exception {
        if (!"https".equalsIgnoreCase(source.getScheme())) throw new IOException(description + ": разрешён только HTTPS.");
        if (Files.isRegularFile(destination)) {
            boolean sizeOk = expectedSize <= 0 || Files.size(destination) == expectedSize;
            boolean hashOk = expectedSha1 == null || expectedSha1.isBlank() || sha1(destination).equalsIgnoreCase(expectedSha1);
            if (sizeOk && hashOk) return;
            Files.delete(destination);
        }
        Files.createDirectories(destination.getParent());
        Path temporary = destination.resolveSibling(destination.getFileName() + ".download-" + java.util.UUID.randomUUID());
        try {
            HttpRequest request = HttpRequest.newBuilder(source).timeout(java.time.Duration.ofMinutes(5)).GET().build();
            HttpResponse<Path> response = http.send(request, HttpResponse.BodyHandlers.ofFile(temporary));
            if (!"https".equalsIgnoreCase(response.uri().getScheme())) throw new IOException(description + ": небезопасное перенаправление.");
            if (response.statusCode() != 200) throw new IOException(description + ": HTTP " + response.statusCode());
            if (expectedSize > 0 && Files.size(temporary) != expectedSize) throw new IOException(description + ": размер не совпадает.");
            if (expectedSha1 != null && !expectedSha1.isBlank() && !sha1(temporary).equalsIgnoreCase(expectedSha1))
                throw new IOException(description + ": SHA-1 не совпадает.");
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private String stringValue(JsonObject object, String key) {
        return object != null && object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }

    private long longValue(JsonObject object, String key) {
        try { return object != null && object.has(key) ? object.get(key).getAsLong() : -1L; }
        catch (RuntimeException ignored) { return -1L; }
    }

    private Path javaExecutable(boolean windowless) throws IOException {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        String executable = windows ? (windowless ? "javaw.exe" : "java.exe") : "java";
        Path bundled = Path.of(System.getProperty("java.home"), "bin", executable);
        if (Files.isRegularFile(bundled)) return bundled;
        if (windowless && windows) {
            Path consoleJava = Path.of(System.getProperty("java.home"), "bin", "java.exe");
            if (Files.isRegularFile(consoleJava)) return consoleJava;
        }
        throw new IOException("В комплекте лаунчера не найден Java Runtime: " + bundled);
    }

    private String forgeVersionFromId(String id) {
        Matcher matcher = Pattern.compile("(?:^|-)forge-([0-9]+(?:\\.[0-9]+)*)$").matcher(id);
        return matcher.find() ? matcher.group(1) : null;
    }

    private int compareVersions(String left, String right) {
        String[] a = left.split("\\.");
        String[] b = right.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int av = i < a.length ? parseNumber(a[i]) : 0;
            int bv = i < b.length ? parseNumber(b[i]) : 0;
            if (av != bv) return Integer.compare(av, bv);
        }
        return 0;
    }

    private int parseNumber(String value) {
        try { return Integer.parseInt(value); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private JsonArray mergedLibraries(JsonObject forge, JsonObject parent) {
        JsonArray result = new JsonArray();
        Set<String> seen = new HashSet<>();
        if (parent != null && parent.has("libraries")) addLibraries(result, seen, parent.getAsJsonArray("libraries"));
        if (forge.has("libraries")) addLibraries(result, seen, forge.getAsJsonArray("libraries"));
        return result;
    }

    private void addLibraries(JsonArray target, Set<String> seen, JsonArray source) {
        for (JsonElement element : source) {
            if (!element.isJsonObject()) continue;
            JsonObject object = element.getAsJsonObject();
            String name = object.has("name") ? object.get("name").getAsString() : object.toString();
            if (seen.add(name)) target.add(object);
        }
    }

    private String stringFrom(JsonObject primary, JsonObject fallback, String parent, String key) {
        if (primary.has(parent) && primary.get(parent).isJsonObject() && primary.getAsJsonObject(parent).has(key))
            return primary.getAsJsonObject(parent).get(key).getAsString();
        if (fallback != null && fallback.has(parent) && fallback.get(parent).isJsonObject()
                && fallback.getAsJsonObject(parent).has(key)) return fallback.getAsJsonObject(parent).get(key).getAsString();
        return "";
    }

    private Path libraryPath(Path root, JsonObject artifact) throws IOException {
        Path libraries = root.resolve("libraries").toAbsolutePath().normalize();
        String relative = artifact.has("path") ? artifact.get("path").getAsString() : "";
        if (relative.isBlank() || relative.startsWith("/") || relative.contains(":") || relative.contains("\\"))
            throw new IOException("Некорректный путь библиотеки Forge.");
        Path supplied = Path.of(relative);
        if (supplied.isAbsolute() || java.util.stream.StreamSupport.stream(supplied.spliterator(), false)
                .anyMatch(part -> part.toString().equals("..") || part.toString().equals(".")))
            throw new IOException("Путь библиотеки Forge выходит за каталог libraries.");
        Path resolved = libraries.resolve(supplied).normalize();
        if (!resolved.startsWith(libraries)) throw new IOException("Путь библиотеки Forge выходит за каталог libraries.");
        return resolved;
    }

    private void ensureLibrary(Path destination, JsonObject artifact) throws Exception {
        String expectedSha1 = artifact.has("sha1") ? artifact.get("sha1").getAsString() : "";
        long expectedSize = artifact.has("size") ? artifact.get("size").getAsLong() : -1L;
        if (!artifact.has("url")) {
            if (Files.isRegularFile(destination) && (expectedSha1.isBlank() || sha1(destination).equalsIgnoreCase(expectedSha1))) return;
            throw new IOException("Отсутствует URL библиотеки: " + destination.getFileName());
        }
        ensureVerifiedDownload(URI.create(artifact.get("url").getAsString()), destination,
                expectedSha1, expectedSize, "Библиотека " + destination.getFileName());
    }

    private void extractNative(Path root, JsonObject library, Path target) throws Exception {
        if (!library.has("natives") || !library.get("natives").isJsonObject()
                || !library.getAsJsonObject("natives").has("windows")) return;
        JsonObject downloads = library.has("downloads") && library.get("downloads").isJsonObject()
                ? library.getAsJsonObject("downloads") : null;
        if (downloads == null || !downloads.has("classifiers")) return;
        String classifier = library.getAsJsonObject("natives").get("windows").getAsString().replace("${arch}", "64");
        JsonObject classifiers = downloads.getAsJsonObject("classifiers");
        if (!classifiers.has(classifier)) return;
        JsonObject artifact = classifiers.getAsJsonObject(classifier);
        Path jar = libraryPath(root, artifact);
        ensureLibrary(jar, artifact);
        Set<String> excludes = new HashSet<>();
        if (library.has("extract") && library.get("extract").isJsonObject()
                && library.getAsJsonObject("extract").has("exclude")) {
            for (JsonElement exclude : library.getAsJsonObject("extract").getAsJsonArray("exclude")) excludes.add(exclude.getAsString());
        }
        try (JarFile archive = new JarFile(jar.toFile())) {
            var entries = archive.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || name.startsWith("META-INF/")) continue;
                boolean excluded = excludes.stream().anyMatch(name::startsWith);
                if (excluded || name.startsWith("/") || name.contains("..")) continue;
                Path output = target.resolve(name).normalize();
                if (!output.startsWith(target)) continue;
                Files.createDirectories(output.getParent());
                try (InputStream input = archive.getInputStream(entry)) {
                    Files.copy(input, output, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private boolean rulesAllow(JsonObject item) {
        if (!item.has("rules") || !item.get("rules").isJsonArray()) return true;
        boolean allowed = false;
        JsonArray rules = item.getAsJsonArray("rules");
        for (JsonElement ruleElement : rules) {
            if (!ruleElement.isJsonObject()) continue;
            JsonObject rule = ruleElement.getAsJsonObject();
            if (ruleMatches(rule)) allowed = rule.has("action") && rule.get("action").getAsString().equals("allow");
        }
        return allowed;
    }

    private boolean ruleMatches(JsonObject rule) {
        if (rule.has("os") && rule.get("os").isJsonObject()) {
            JsonObject os = rule.getAsJsonObject("os");
            String name = System.getProperty("os.name").toLowerCase(Locale.ROOT);
            if (os.has("name") && !name.contains(os.get("name").getAsString().toLowerCase(Locale.ROOT))) return false;
            String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
            if (arch.equals("amd64") || arch.equals("x86_64")) arch = "x86_64";
            else if (arch.equals("x86") || arch.equals("i386") || arch.equals("i686")) arch = "x86";
            else if (arch.equals("arm64")) arch = "aarch64";
            if (os.has("arch") && !arch.matches(os.get("arch").getAsString())) return false;
        }
        if (rule.has("features") && rule.get("features").isJsonObject()) {
            JsonObject features = rule.getAsJsonObject("features");
            for (Map.Entry<String, JsonElement> feature : features.entrySet()) {
                boolean current = switch (feature.getKey()) {
                    case "has_custom_resolution" -> false;
                    case "is_demo_user", "has_quick_plays_support", "is_quick_play_singleplayer", "is_quick_play_multiplayer", "is_quick_play_realms" -> false;
                    default -> false;
                };
                if (feature.getValue().getAsBoolean() != current) return false;
            }
        }
        return true;
    }

    private List<String> arguments(JsonObject version, String key, Map<String, String> placeholders) {
        List<String> result = new ArrayList<>();
        if (!version.has("arguments") || !version.get("arguments").isJsonObject()) return result;
        JsonObject arguments = version.getAsJsonObject("arguments");
        if (!arguments.has(key) || !arguments.get(key).isJsonArray()) return result;
        for (JsonElement argument : arguments.getAsJsonArray(key)) {
            if (argument.isJsonPrimitive()) result.add(replace(argument.getAsString(), placeholders));
            else if (argument.isJsonObject()) {
                JsonObject conditional = argument.getAsJsonObject();
                if (!rulesAllow(conditional)) continue;
                JsonElement value = conditional.get("value");
                if (value == null) continue;
                if (value.isJsonArray()) {
                    for (JsonElement part : value.getAsJsonArray()) result.add(replace(part.getAsString(), placeholders));
                } else if (value.isJsonPrimitive()) result.add(replace(value.getAsString(), placeholders));
            }
        }
        return result;
    }

    private String replace(String value, Map<String, String> placeholders) {
        String result = value;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) result = result.replace(entry.getKey(), entry.getValue());
        return result;
    }

    private String sha1(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    private String tail(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(value.length() - maxLength);
    }
}
