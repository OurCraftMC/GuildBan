package com.guildban.net;

import com.guildban.GuildBanPlugin;
import com.guildban.ban.BannedPlayer;
import com.guildban.config.Settings;
import com.guildban.config.Subscription;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 定时把订阅服务器的封禁名单拉回来，合并进本地缓存。
 *
 * <p>拉取方式：以 {@code GUILDBAN} 虚拟主机名做一次服务器列表 Ping，
 * 对方插件把加密名单塞在 MOTD 里返回。不占额外端口、不走 HTTP。</p>
 *
 * <p>连续失败时按 1 → 2 → 4 → 8 … 轮跳过对方，
 * 避免对方临时宕机时把日志刷爆。</p>
 */
public final class SubscriptionPoller implements Runnable {

    private final GuildBanPlugin plugin;

    /** 地址 -> 还要跳过几轮。 */
    private final Map<String, Integer> skipRounds = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);

    public SubscriptionPoller(GuildBanPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            Settings settings = plugin.settings();
            List<Subscription> subscriptions = settings.subscriptions;
            if (subscriptions.isEmpty()) {
                return;
            }

            boolean changed = false;
            for (Subscription subscription : subscriptions) {
                int skip = skipRounds.getOrDefault(subscription.address(), 0);
                if (skip > 0) {
                    skipRounds.put(subscription.address(), skip - 1);
                    continue;
                }
                if (pull(subscription, settings)) {
                    skipRounds.remove(subscription.address());
                    changed = true;
                } else {
                    skipRounds.put(subscription.address(), Math.min(32, Math.max(1, skip * 2)));
                }
            }

            if (changed) {
                plugin.cache().save();
            }
        } catch (Exception e) {
            plugin.notifyAdmins("&c[GuildBan] 拉取名单时出现异常：" + e);
            plugin.getLogger().fine("Subscription refresh failed: " + e);
        } finally {
            running.set(false);
        }
    }

    /**
     * 立刻把所有订阅拉一遍（忽略失败退避），供 {@code /gban interval} 手动触发。
     *
     * @return 成功拉取的服务器数量；-1 表示上一轮还没结束
     */
    public int collectOnce() {
        if (!running.compareAndSet(false, true)) {
            return -1;
        }
        try {
            Settings settings = plugin.settings();
            List<Subscription> subscriptions = settings.subscriptions;
            if (subscriptions.isEmpty()) {
                return 0;
            }
            int success = 0;
            for (Subscription subscription : subscriptions) {
                if (pull(subscription, settings)) {
                    skipRounds.remove(subscription.address());
                    success++;
                }
            }
            if (success > 0) {
                plugin.cache().save();
            }
            return success;
        } catch (Exception e) {
            plugin.notifyAdmins("&c[GuildBan] 手动拉取失败：" + e);
            plugin.getLogger().fine("Manual ban-list pull failed: " + e);
            return 0;
        } finally {
            running.set(false);
        }
    }

    /** @return 是否成功拉取并合并 */
    private boolean pull(Subscription subscription, Settings settings) {
        String payload;
        try {
            payload = fetchPayload(subscription, settings);
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            plugin.notifyAdmins("&c[GuildBan] 连不上 " + subscription.address() + "：" + reason
                    + " &7（稍后自动重试）");
            plugin.getLogger().fine("Cannot reach " + subscription.address() + ": " + reason);
            return false;
        }

        Map<UUID, BannedPlayer> parsed = parsePayload(payload);
        if (parsed == null) {
            plugin.notifyAdmins("&c[GuildBan] " + subscription.address() + " 返回的名单无法解析"
                    + "（对方可能不是 GuildBan 或版本不一致）");
            plugin.getLogger().fine(subscription.address() + " returned malformed ban-list data");
            return false;
        }

        plugin.cache().replaceRemoteBans(subscription.address(), parsed);
        return true;
    }

    /**
     * 解析明文载荷：{@code [{"uuid":"...","name":"Steve","reason":"..."}]}。
     *
     * <p>同时兼容没有 name 的旧载荷，以及元素直接是 UUID 字符串的老格式。</p>
     */
    private static Map<UUID, BannedPlayer> parsePayload(String plain) {
        try {
            JsonElement root = JsonParser.parseString(plain);
            if (!root.isJsonArray()) {
                return null;
            }
            Map<UUID, BannedPlayer> result = new HashMap<>();
            for (JsonElement element : root.getAsJsonArray()) {
                if (element.isJsonObject()) {
                    JsonObject object = element.getAsJsonObject();
                    if (!object.has("uuid")) {
                        continue;
                    }
                    UUID uuid = UUID.fromString(object.get("uuid").getAsString());
                    String name = object.has("name") && !object.get("name").isJsonNull()
                            ? object.get("name").getAsString() : "";
                    String reason = object.has("reason") && !object.get("reason").isJsonNull()
                            ? object.get("reason").getAsString() : "";
                    result.putIfAbsent(uuid, new BannedPlayer(uuid, name, reason));
                } else if (element.isJsonPrimitive()) {
                    UUID uuid = UUID.fromString(element.getAsString());
                    result.putIfAbsent(uuid, new BannedPlayer(uuid, "", ""));
                }
            }
            return result;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String fetchPayload(Subscription subscription, Settings settings) throws IOException {
        String motd = ServerPingClient.fetchMotd(subscription.host(), subscription.port(), settings.readTimeoutMillis);
        if (motd == null || motd.isBlank()) {
            throw new IOException("对方返回了空名单（对方可能没开 Ping 分发）");
        }
        return motd.trim();
    }
}
