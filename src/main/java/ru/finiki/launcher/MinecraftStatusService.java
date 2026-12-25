package ru.finiki.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public final class MinecraftStatusService {
    private static final int MINECRAFT_1_20_1_PROTOCOL = 763;

    public ServerStatus ping(String address, int defaultPort) throws IOException {
        HostPort target = parseAddress(address, defaultPort);
        long started = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(target.host(), target.port()), 3500);
            socket.setSoTimeout(3500);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            DataInputStream input = new DataInputStream(socket.getInputStream());

            ByteArrayOutputStream handshake = new ByteArrayOutputStream();
            DataOutputStream packet = new DataOutputStream(handshake);
            writeVarInt(packet, 0);
            writeVarInt(packet, MINECRAFT_1_20_1_PROTOCOL);
            writeString(packet, target.host());
            packet.writeShort(target.port());
            writeVarInt(packet, 1);
            writePacket(output, handshake.toByteArray());

            ByteArrayOutputStream request = new ByteArrayOutputStream();
            writeVarInt(new DataOutputStream(request), 0);
            writePacket(output, request.toByteArray());

            int packetLength = readVarInt(input);
            if (packetLength < 1 || packetLength > 1_048_576) throw new IOException("Некорректный ответ сервера.");
            int packetId = readVarInt(input);
            if (packetId != 0) throw new IOException("Сервер вернул неизвестный пакет статуса.");
            int jsonLength = readVarInt(input);
            if (jsonLength < 2 || jsonLength > packetLength) throw new IOException("Некорректный JSON статуса сервера.");
            byte[] jsonBytes = input.readNBytes(jsonLength);
            if (jsonBytes.length != jsonLength) throw new IOException("Сервер оборвал ответ.");

            JsonObject status = JsonParser.parseString(new String(jsonBytes, StandardCharsets.UTF_8)).getAsJsonObject();
            String motd = status.has("description") ? componentText(status.get("description")) : "Minecraft сервер";
            String version = status.has("version") && status.get("version").isJsonObject()
                    ? status.getAsJsonObject("version").get("name").getAsString() : "неизвестно";
            int online = -1;
            int maximum = -1;
            if (status.has("players") && status.get("players").isJsonObject()) {
                JsonObject players = status.getAsJsonObject("players");
                if (players.has("online")) online = players.get("online").getAsInt();
                if (players.has("max")) maximum = players.get("max").getAsInt();
            }
            long latency = (System.nanoTime() - started) / 1_000_000L;
            return new ServerStatus(true, target.host(), target.port(), online, maximum, version, motd, latency);
        } catch (IllegalArgumentException error) {
            throw new IOException("Неверный адрес сервера: " + error.getMessage(), error);
        }
    }

    private HostPort parseAddress(String address, int defaultPort) throws IOException {
        if (address == null || address.isBlank()) throw new IOException("Адрес сервера не указан в настройках.");
        String value = address.trim();
        if (value.startsWith("[")) {
            int closing = value.indexOf(']');
            if (closing < 0) throw new IOException("IPv6-адрес должен быть заключён в квадратные скобки.");
            String host = value.substring(1, closing);
            String tail = value.substring(closing + 1);
            if (host.isBlank()) throw new IOException("IPv6-адрес пуст.");
            if (tail.isBlank()) return new HostPort(host, defaultPort);
            if (!tail.startsWith(":") || !tail.substring(1).matches("\\d{1,5}"))
                throw new IOException("После IPv6-адреса ожидается порт, например [2001:db8::1]:25565.");
            int port = Integer.parseInt(tail.substring(1));
            if (port < 1 || port > 65535) throw new IOException("Порт должен быть от 1 до 65535.");
            return new HostPort(host, port);
        }
        int colon = value.lastIndexOf(':');
        if (colon > 0 && value.indexOf(':') == colon) {
            String possiblePort = value.substring(colon + 1);
            if (possiblePort.matches("\\d{1,5}")) {
                int port = Integer.parseInt(possiblePort);
                if (port < 1 || port > 65535) throw new IOException("Порт должен быть от 1 до 65535.");
                return new HostPort(value.substring(0, colon), port);
            }
        }
        if (value.contains(":")) throw new IOException("Для IPv6 укажи адрес в квадратных скобках, например [2001:db8::1]:25565.");
        return new HostPort(value, defaultPort);
    }

    private String componentText(JsonElement element) {
        if (element == null || element.isJsonNull()) return "";
        if (element.isJsonPrimitive()) return element.getAsString();
        if (element.isJsonArray()) {
            StringBuilder result = new StringBuilder();
            for (JsonElement part : element.getAsJsonArray()) result.append(componentText(part));
            return result.toString();
        }
        JsonObject object = element.getAsJsonObject();
        StringBuilder result = new StringBuilder();
        if (object.has("text")) result.append(object.get("text").getAsString());
        if (object.has("translate") && result.isEmpty()) result.append(object.get("translate").getAsString());
        if (object.has("extra") && object.get("extra").isJsonArray()) {
            JsonArray extra = object.getAsJsonArray("extra");
            for (JsonElement part : extra) result.append(componentText(part));
        }
        return result.toString();
    }

    private void writePacket(DataOutputStream output, byte[] payload) throws IOException {
        writeVarInt(output, payload.length);
        output.write(payload);
        output.flush();
    }

    private void writeString(DataOutputStream output, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(output, bytes.length);
        output.write(bytes);
    }

    private void writeVarInt(DataOutputStream output, int value) throws IOException {
        while ((value & 0xFFFFFF80) != 0) {
            output.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        output.writeByte(value);
    }

    private int readVarInt(DataInputStream input) throws IOException {
        int result = 0;
        int position = 0;
        byte current;
        do {
            current = input.readByte();
            result |= (current & 0x7F) << position;
            position += 7;
            if (position >= 32) throw new IOException("Слишком длинный VarInt в ответе сервера.");
        } while ((current & 0x80) != 0);
        return result;
    }

    private record HostPort(String host, int port) { }

    public record ServerStatus(boolean online, String host, int port, int onlinePlayers,
                               int maximumPlayers, String version, String motd, long latencyMs) { }
}
