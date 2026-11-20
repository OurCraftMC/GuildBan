package com.guildban.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * 极简版"服务器列表 Ping"客户端。
 *
 * <p>GuildBan 的免 HTTP 分发方式就藏在这里：订阅方用一个假的虚拟主机名
 * {@code GUILDBAN} 去 ping 对方的服务器，对方插件把加密后的名单塞进 MOTD 返回。
 * 整个过程不占端口、不走额外服务，还能蹭到服务端自带的反压/限流。</p>
 *
 * <p>协议实现参考 wiki.vg 的 Server List Ping，握手 + 状态请求两步。</p>
 */
public final class ServerPingClient {

    /**
     * 假的虚拟主机名。
     *
     * <p>这是 GuildBan 自己的协议标识：广播方只认这个主机名，
     * 普通玩家在多人游戏列表里看到的 MOTD 不受影响。</p>
     */
    public static final String VIRTUAL_HOST = "GUILDBAN";

    private static final int PROTOCOL_VERSION = 4;

    private ServerPingClient() {
    }

    /**
     * 连接 {@code host:port} 并以 {@code GUILDBAN} 身份请求状态，返回 MOTD 文本。
     *
     * @throws IOException 连接失败、超时或对方返回的不是合法状态包
     */
    public static String fetchMotd(String host, int port, int timeoutMillis) throws IOException {
        try (Socket socket = new Socket()) {
            socket.setSoTimeout(timeoutMillis);
            socket.connect(new InetSocketAddress(host, port), timeoutMillis);

            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());

            writeHandshake(out, host, port);
            // 状态请求：长度 1，包 ID 0x00
            out.writeByte(0x01);
            out.writeByte(0x00);
            out.flush();

            int packetLength = readVarInt(in);
            if (packetLength <= 0) {
                throw new EOFException("Empty status packet");
            }
            int packetId = readVarInt(in);
            if (packetId != 0x00) {
                throw new IOException("Unexpected packet id " + packetId);
            }
            int jsonLength = readVarInt(in);
            if (jsonLength <= 0) {
                throw new IOException("Unexpected json length " + jsonLength);
            }
            byte[] json = new byte[jsonLength];
            in.readFully(json);

            return extractMotd(new String(json, StandardCharsets.UTF_8));
        }
    }

    private static void writeHandshake(DataOutputStream out, String host, int port) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream handshake = new DataOutputStream(buffer);

        handshake.writeByte(0x00);                       // 包 ID：握手
        writeVarInt(handshake, PROTOCOL_VERSION);        // 协议版本（状态查询不校验）
        writeVarInt(handshake, VIRTUAL_HOST.length());   // 虚拟主机名长度
        handshake.writeBytes(VIRTUAL_HOST);              // 虚拟主机名（UTF-8 单字节）
        handshake.writeShort(port);                      // 端口
        writeVarInt(handshake, 1);                       // 下一状态：status
        handshake.flush();

        writeVarInt(out, buffer.size());
        out.write(buffer.toByteArray());
    }

    /** MOTD 在 JSON 里既可能是纯字符串，也可能是 {@code {"text": "...", "extra": [...]}}。 */
    private static String extractMotd(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            throw new IllegalStateException("Status response is not an object");
        }
        JsonObject object = root.getAsJsonObject();
        JsonElement description = object.get("description");
        if (description == null) {
            throw new IllegalStateException("Status response has no description");
        }
        return flatten(description);
    }

    private static String flatten(JsonElement element) {
        if (element.isJsonPrimitive()) {
            return element.getAsString();
        }
        if (!element.isJsonObject()) {
            return "";
        }
        JsonObject object = element.getAsJsonObject();
        StringBuilder sb = new StringBuilder();
        if (object.has("text")) {
            sb.append(object.get("text").getAsString());
        }
        if (object.has("extra")) {
            for (JsonElement child : object.getAsJsonArray("extra")) {
                sb.append(flatten(child));
            }
        }
        return sb.toString();
    }

    private static void writeVarInt(DataOutputStream out, int value) throws IOException {
        int remaining = value;
        while (true) {
            if ((remaining & ~0x7F) == 0) {
                out.writeByte(remaining);
                return;
            }
            out.writeByte((remaining & 0x7F) | 0x80);
            remaining >>>= 7;
        }
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        int position = 0;
        while (true) {
            int current = in.read();
            if (current == -1) {
                throw new EOFException("Stream ended while reading VarInt");
            }
            value |= (current & 0x7F) << position;
            if ((current & 0x80) == 0) {
                return value;
            }
            position += 7;
            if (position > 35) {
                throw new IOException("VarInt too big");
            }
        }
    }
}
