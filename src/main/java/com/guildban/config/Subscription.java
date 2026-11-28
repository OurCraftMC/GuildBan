package com.guildban.config;

import java.util.Locale;

/**
 * 一条订阅记录：从哪台服务器拉取封禁名单。
 *
 * @param host 对方地址
 * @param port 对方的游戏端口
 */
public record Subscription(String host, int port) {

    /** 用于日志 / 配置中显示的唯一标识，例如 {@code mc.example.com:25565}。 */
    public String address() {
        return host.toLowerCase(Locale.ROOT) + ":" + port;
    }
}
