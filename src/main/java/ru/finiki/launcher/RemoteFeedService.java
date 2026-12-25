package ru.finiki.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public final class RemoteFeedService {
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public List<FeedItem> load(String url, String arrayKey) throws Exception {
        if (url == null || url.isBlank()) return List.of();
        URI uri = URI.create(url.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("Для ленты допускается HTTPS-адрес без логина, пароля и фрагмента.");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (!"https".equalsIgnoreCase(response.uri().getScheme()) || response.uri().getUserInfo() != null)
            throw new IllegalStateException("Перенаправление ленты на небезопасный адрес запрещено.");
        if (response.statusCode() != 200) throw new IllegalStateException("Сервер ленты вернул HTTP " + response.statusCode());
        if (response.body().length() > 2_000_000) throw new IllegalStateException("JSON-лента превышает лимит 2 МБ.");
        JsonElement root = JsonParser.parseString(response.body());
        JsonArray array;
        if (root.isJsonArray()) array = root.getAsJsonArray();
        else if (root.isJsonObject() && root.getAsJsonObject().has(arrayKey)) array = root.getAsJsonObject().getAsJsonArray(arrayKey);
        else throw new IllegalStateException("JSON ленты должен быть массивом или содержать поле " + arrayKey + ".");

        List<FeedItem> items = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String title = value(item, "title");
            if (title.isBlank()) continue;
            String itemUrl = value(item, "url");
            if (!itemUrl.isBlank()) {
                try {
                    if (!"https".equalsIgnoreCase(URI.create(itemUrl).getScheme())) itemUrl = "";
                } catch (IllegalArgumentException ignored) {
                    itemUrl = "";
                }
            }
            String summary = value(item, "summary");
            if (summary.length() > 5000) summary = summary.substring(0, 5000);
            items.add(new FeedItem(title.substring(0, Math.min(title.length(), 180)), summary,
                    value(item, "date"), itemUrl, value(item, "category"),
                    item.has("unlocked") && item.get("unlocked").getAsBoolean()));
            if (items.size() >= 200) break;
        }
        return List.copyOf(items);
    }

    private String value(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }

    public record FeedItem(String title, String summary, String date, String url, String category, boolean unlocked) { }
}
