package ru.finiki.launcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class ModAnalysisService {
    private static final Pattern MODS_BLOCK = Pattern.compile("(?s)\\[\\[mods\\]\\](.*?)(?=\\[\\[|\\z)");
    private static final Pattern MOD_ID = Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern DEPENDENCY_BLOCK = Pattern.compile("(?s)\\[\\[dependencies\\.([A-Za-z0-9_.-]+)\\]\\](.*?)(?=\\[\\[|\\z)");
    private static final Pattern DEPENDENCY_ID = Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']([^\"']+)[\"']");

    public Analysis analyze(Path modsDirectory) {
        if (!Files.isDirectory(modsDirectory)) return new Analysis(0, List.of(), List.of(), List.of(), List.of());
        List<String> invalid = new ArrayList<>();
        List<String> identifiers = new ArrayList<>();
        List<String> dependencies = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> files = Files.list(modsDirectory)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .toList()) {
                scanned++;
                try (JarFile jar = new JarFile(file.toFile())) {
                    JarEntry metadata = jar.getJarEntry("META-INF/mods.toml");
                    if (metadata == null) continue;
                    String toml;
                    try (var input = jar.getInputStream(metadata)) {
                        toml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    Matcher modsBlock = MODS_BLOCK.matcher(toml);
                    boolean found = false;
                    while (modsBlock.find()) {
                        Matcher matcher = MOD_ID.matcher(modsBlock.group(1));
                        while (matcher.find()) {
                            found = true;
                            identifiers.add(matcher.group(1).toLowerCase(Locale.ROOT) + " → " + file.getFileName());
                        }
                    }
                    if (!found) invalid.add(file.getFileName() + ": блок [[mods]] не содержит modId.");
                    Matcher dependencyMatcher = DEPENDENCY_BLOCK.matcher(toml);
                    while (dependencyMatcher.find()) {
                        String owner = dependencyMatcher.group(1).toLowerCase(Locale.ROOT);
                        String block = dependencyMatcher.group(2);
                        Matcher dependencyId = DEPENDENCY_ID.matcher(block);
                        if (dependencyId.find() && block.matches("(?s).*mandatory\\s*=\\s*true.*")) {
                            dependencies.add(owner + " → " + dependencyId.group(1).toLowerCase(Locale.ROOT) + " → " + file.getFileName());
                        }
                    }
                } catch (IOException error) {
                    invalid.add(file.getFileName() + ": JAR повреждён или недоступен.");
                }
            }
        } catch (IOException error) {
            invalid.add("Не удалось прочитать папку mods: " + error.getMessage());
        }

        Map<String, Integer> counts = new HashMap<>();
        for (String line : identifiers) counts.merge(line.substring(0, line.indexOf(" → ")), 1, Integer::sum);
        List<String> duplicates = counts.entrySet().stream().filter(entry -> entry.getValue() > 1)
                .map(entry -> "Повтор modId: " + entry.getKey() + " (" + entry.getValue() + " файла)")
                .sorted().toList();
        java.util.Set<String> available = new java.util.HashSet<>(counts.keySet());
        List<String> missing = dependencies.stream().filter(dep -> {
            String[] parts = dep.split(" → ", 3);
            return parts.length == 3 && !available.contains(parts[1]);
        }).map(dep -> {
            String[] parts = dep.split(" → ", 3);
            return "Не найдена обязательная зависимость " + parts[1] + " для " + parts[0] + " (" + parts[2] + ")";
        }).distinct().sorted().toList();
        return new Analysis(scanned, identifiers, duplicates, missing, invalid);
    }

    public record Analysis(int scannedJars, List<String> identifiers,
                           List<String> duplicateIds, List<String> missingDependencies, List<String> invalidFiles) {
        public boolean hasWarnings() { return !duplicateIds.isEmpty() || !missingDependencies.isEmpty() || !invalidFiles.isEmpty(); }
    }
}
