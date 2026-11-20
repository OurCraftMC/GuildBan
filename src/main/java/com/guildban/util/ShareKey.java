package com.guildban.util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 订阅密钥的编解码。
 *
 * <p>密钥 = Base64({@code 域名:端口})，例如 {@code bWMuZXhhbXBsZS5jb206MjU1NjU=}。
 * 它只负责把"对方地址 + 端口"打包成一段方便复制粘贴的文本，不含任何机密：
 * 封禁名单本身是以明文形式随服务器列表 Ping 传输的。</p>
 */
public final class ShareKey {

    private ShareKey() {
    }

    /** 把地址和端口打包成密钥。 */
    public static String encode(String host, int port) {
        String raw = host + ":" + port;
        return Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 解析密钥。
     *
     * @return {@code [host, port]}，格式不对返回 {@code null}
     */
    public static String[] decode(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String raw;
        try {
            raw = new String(Base64.getDecoder().decode(key), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
        int colon = raw.lastIndexOf(':');
        if (colon <= 0 || colon == raw.length() - 1) {
            return null;
        }
        String host = raw.substring(0, colon);
        String port = raw.substring(colon + 1);
        if (host.isBlank() || host.contains(":") || !port.matches("\\d{1,5}")) {
            return null;
        }
        int portNumber;
        try {
            portNumber = Integer.parseInt(port);
        } catch (NumberFormatException e) {
            return null;
        }
        if (portNumber < 1 || portNumber > 65535) {
            return null;
        }
        return new String[]{host, String.valueOf(portNumber)};
    }
}
