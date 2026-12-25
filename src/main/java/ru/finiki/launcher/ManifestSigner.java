package ru.finiki.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ManifestSigner {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private ManifestSigner() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            printUsage();
            System.exit(2);
        }
        switch (args[0]) {
            case "generate" -> {
                if (args.length != 3) { printUsage(); throw new IllegalArgumentException("Для generate нужны два пути."); }
                generate(Path.of(args[1]), Path.of(args[2]));
            }
            case "sign" -> {
                if (args.length != 3) { printUsage(); throw new IllegalArgumentException("Для sign нужны два пути."); }
                sign(Path.of(args[1]), Path.of(args[2]));
            }
            default -> { printUsage(); throw new IllegalArgumentException("Неизвестная команда: " + args[0]); }
        }
    }

    private static void printUsage() {
        System.out.println("Команды: generate <private.key> <public.key> | sign <manifest.json> <private.key>");
    }

    private static void generate(Path privateFile, Path publicFile) throws Exception {
        if (Files.exists(privateFile) || Files.exists(publicFile))
            throw new IllegalArgumentException("Один из файлов ключа уже существует. Выбери новые имена, чтобы не перезаписать ключ.");
        if (privateFile.toAbsolutePath().normalize().equals(publicFile.toAbsolutePath().normalize()))
            throw new IllegalArgumentException("Пути приватного и публичного ключа должны отличаться.");
        if (privateFile.getParent() != null) Files.createDirectories(privateFile.getParent());
        if (publicFile.getParent() != null) Files.createDirectories(publicFile.getParent());
        KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
        KeyPair pair = generator.generateKeyPair();
        Files.writeString(privateFile, Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()), java.nio.file.StandardOpenOption.CREATE_NEW);
        Files.writeString(publicFile, Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()), java.nio.file.StandardOpenOption.CREATE_NEW);
        System.out.println("Создан Ed25519 ключ. Private key хранить только у администратора и не публиковать.");
        System.out.println("Публичный ключ для настроек лаунчера: " + publicFile.toAbsolutePath());
    }

    private static void sign(Path manifestFile, Path privateFile) throws Exception {
        UpdateService.Manifest manifest = GSON.fromJson(Files.readString(manifestFile), UpdateService.Manifest.class);
        if (manifest == null || manifest.version() == null || manifest.minecraft() == null || manifest.loader() == null
                || manifest.forge() == null || manifest.files() == null)
            throw new IllegalArgumentException("Манифест неполный.");
        if (!"1.20.1".equals(manifest.minecraft()) || !"forge".equalsIgnoreCase(manifest.loader()))
            throw new IllegalArgumentException("Для FINIKI требуется Minecraft 1.20.1 и loader=forge.");
        byte[] encodedKey = Base64.getDecoder().decode(Files.readString(privateFile).trim());
        var privateKey = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(encodedKey));
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(payload(manifest).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String signature = Base64.getEncoder().encodeToString(signer.sign());
        UpdateService.Manifest signed = new UpdateService.Manifest(manifest.version(), manifest.minecraft(),
                manifest.loader(), manifest.forge(), manifest.files(), signature);
        Files.writeString(manifestFile, GSON.toJson(signed));
        System.out.println("Манифест подписан: " + manifestFile.toAbsolutePath());
    }

    private static String payload(UpdateService.Manifest manifest) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("version", manifest.version());
        payload.put("minecraft", manifest.minecraft());
        payload.put("loader", manifest.loader());
        payload.put("forge", manifest.forge());
        payload.put("files", manifest.files());
        return GSON.toJson(payload);
    }
}
