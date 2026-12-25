package ru.finiki.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;

public final class MicrosoftAuthService {
    private static final String TENANT = "consumers";
    private static final String SCOPE = "XboxLive.signin offline_access";
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public DeviceCode beginDeviceFlow(String clientId) throws Exception {
        requireClientId(clientId);
        JsonObject response = postForm(
                "https://login.microsoftonline.com/" + TENANT + "/oauth2/v2.0/devicecode",
                "client_id=" + encode(clientId) + "&scope=" + encode(SCOPE));
        return new DeviceCode(
                required(response, "device_code"),
                required(response, "user_code"),
                required(response, "verification_uri"),
                Math.max(60, response.has("expires_in") ? response.get("expires_in").getAsInt() : 900),
                Math.max(5, response.has("interval") ? response.get("interval").getAsInt() : 5),
                response.has("message") ? response.get("message").getAsString() : "Откройте страницу входа и введите код.");
    }

    public MinecraftAccount completeDeviceFlow(String clientId, DeviceCode device, Consumer<String> progress) throws Exception {
        requireClientId(clientId);
        Objects.requireNonNull(device, "device");
        long expiresAt = System.nanoTime() + Duration.ofSeconds(device.expiresIn()).toNanos();
        int interval = device.interval();
        JsonObject token = null;

        while (System.nanoTime() < expiresAt) {
            Thread.sleep(Duration.ofSeconds(interval).toMillis());
            JsonObject response = postForm(
                    "https://login.microsoftonline.com/" + TENANT + "/oauth2/v2.0/token",
                    "grant_type=" + encode("urn:ietf:params:oauth:grant-type:device_code")
                            + "&client_id=" + encode(clientId)
                            + "&device_code=" + encode(device.deviceCode()));
            if (response.has("access_token")) {
                token = response;
                break;
            }
            String error = response.has("error") ? response.get("error").getAsString() : "unknown_error";
            switch (error) {
                case "authorization_pending" -> progress.accept("Ожидаем подтверждения входа Microsoft…");
                case "slow_down" -> {
                    interval += 5;
                    progress.accept("Microsoft просит уменьшить частоту проверки. Ожидание увеличено.");
                }
                case "authorization_declined" -> throw new IOException("Вход Microsoft отклонён пользователем.");
                case "expired_token" -> throw new IOException("Код входа истёк. Начни авторизацию заново.");
                case "bad_verification_code" -> throw new IOException("Код подтверждения недействителен.");
                default -> throw new IOException(errorDescription(response, error));
            }
        }
        if (token == null) throw new IOException("Время подтверждения входа истекло.");

        String microsoftAccessToken = required(token, "access_token");
        progress.accept("Проверяем учётную запись Xbox Live…");
        JsonObject xbox = postJson("https://user.auth.xboxlive.com/user/authenticate", xboxUserRequest(microsoftAccessToken));
        String xboxToken = required(xbox, "Token");

        progress.accept("Получаем разрешение Xbox XSTS…");
        JsonObject xsts = postJson("https://xsts.auth.xboxlive.com/xsts/authorize", xstsRequest(xboxToken));
        String xstsToken = required(xsts, "Token");
        String userHash = firstClaim(xsts, "uhs");
        if (userHash.isBlank()) throw new IOException("Xbox не вернул идентификатор пользователя.");
        String xuid = firstClaim(xsts, "xid");
        if (xuid.isBlank()) xuid = jwtClaim(xstsToken, "xid");

        progress.accept("Проверяем лицензию Minecraft Java Edition…");
        JsonObject minecraft = postJson("https://api.minecraftservices.com/authentication/login_with_xbox",
                minecraftLoginRequest(userHash, xstsToken));
        String minecraftToken = required(minecraft, "access_token");

        HttpRequest profileRequest = HttpRequest.newBuilder(URI.create("https://api.minecraftservices.com/minecraft/profile"))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + minecraftToken)
                .GET().build();
        HttpResponse<String> profileResponse = http.send(profileRequest, HttpResponse.BodyHandlers.ofString());
        if (profileResponse.statusCode() != 200) {
            throw new IOException("Minecraft не подтвердил профиль (HTTP " + profileResponse.statusCode()
                    + "). Проверь, что у аккаунта есть Minecraft: Java Edition.");
        }
        JsonObject profile = parse(profileResponse.body());
        String id = required(profile, "id");
        String name = required(profile, "name");
        String skinUrl = firstSkinUrl(profile);
        progress.accept("Аккаунт Minecraft подтверждён: " + name);
        return new MinecraftAccount(id, name, minecraftToken, userHash, xuid, skinUrl);
    }

    private JsonObject xboxUserRequest(String accessToken) {
        JsonObject properties = new JsonObject();
        properties.addProperty("AuthMethod", "RPS");
        properties.addProperty("SiteName", "user.auth.xboxlive.com");
        properties.addProperty("RpsTicket", "d=" + accessToken);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "http://auth.xboxlive.com");
        body.addProperty("TokenType", "JWT");
        return body;
    }

    private JsonObject xstsRequest(String xboxToken) {
        JsonObject properties = new JsonObject();
        properties.addProperty("SandboxId", "RETAIL");
        JsonArray tokens = new JsonArray();
        tokens.add(xboxToken);
        properties.add("UserTokens", tokens);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
        body.addProperty("TokenType", "JWT");
        return body;
    }

    private JsonObject minecraftLoginRequest(String userHash, String xstsToken) {
        JsonObject body = new JsonObject();
        body.addProperty("identityToken", "XBL3.0 x=" + userHash + ";" + xstsToken);
        return body;
    }

    private String firstClaim(JsonObject response, String name) {
        if (!response.has("DisplayClaims") || !response.getAsJsonObject("DisplayClaims").has("xui")) return "";
        JsonArray claims = response.getAsJsonObject("DisplayClaims").getAsJsonArray("xui");
        if (claims.isEmpty() || !claims.get(0).isJsonObject()) return "";
        JsonObject first = claims.get(0).getAsJsonObject();
        return first.has(name) ? first.get(name).getAsString() : "";
    }

    private String jwtClaim(String token, String claim) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) return "";
            JsonObject payload = JsonParser.parseString(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)).getAsJsonObject();
            return payload.has(claim) ? payload.get(claim).getAsString() : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private String firstSkinUrl(JsonObject profile) {
        if (!profile.has("skins") || !profile.get("skins").isJsonArray()) return "";
        JsonArray skins = profile.getAsJsonArray("skins");
        for (JsonElement element : skins) {
            if (element.isJsonObject()) {
                JsonObject skin = element.getAsJsonObject();
                if (skin.has("url")) return skin.get("url").getAsString();
            }
        }
        return "";
    }

    private JsonObject postForm(String url, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (!"https".equalsIgnoreCase(response.uri().getScheme())) throw new IOException("Перенаправление Microsoft OAuth на HTTP запрещено.");
        JsonObject json = parse(response.body());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            if (json.has("error")) return json;
            throw new IOException("Microsoft OAuth вернул HTTP " + response.statusCode() + ".");
        }
        return json;
    }

    private JsonObject postJson(String url, JsonObject body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return sendJson(request);
    }

    private JsonObject sendJson(HttpRequest request) throws Exception {
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (!"https".equalsIgnoreCase(response.uri().getScheme())) throw new IOException("Перенаправление Microsoft OAuth на HTTP запрещено.");
        JsonObject json = parse(response.body());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String message = json.has("Message") ? json.get("Message").getAsString()
                    : json.has("error_description") ? json.get("error_description").getAsString()
                    : json.has("error") ? json.get("error").getAsString() : "HTTP " + response.statusCode();
            throw new IOException("Ошибка авторизации: " + message + " (HTTP " + response.statusCode() + ")");
        }
        return json;
    }

    private JsonObject parse(String value) throws IOException {
        try {
            JsonElement element = JsonParser.parseString(value);
            if (!element.isJsonObject()) throw new IOException("Сервис вернул неожиданный ответ.");
            return element.getAsJsonObject();
        } catch (RuntimeException error) {
            throw new IOException("Не удалось разобрать ответ службы авторизации.", error);
        }
    }

    private String required(JsonObject object, String key) throws IOException {
        if (!object.has(key) || object.get(key).isJsonNull() || object.get(key).getAsString().isBlank())
            throw new IOException("В ответе службы отсутствует поле " + key + ".");
        return object.get(key).getAsString();
    }

    private String errorDescription(JsonObject response, String fallback) {
        return response.has("error_description") ? response.get("error_description").getAsString() : fallback;
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void requireClientId(String clientId) throws IOException {
        if (clientId == null || !clientId.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new IOException("В настройках не указан корректный Microsoft Application (client) ID.");
        }
    }

    public record DeviceCode(String deviceCode, String userCode, String verificationUri,
                             int expiresIn, int interval, String message) { }

    public record MinecraftAccount(String uuid, String username, String accessToken,
                                   String userHash, String xuid, String skinUrl) { }
}
