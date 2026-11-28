package com.guildban.task;

import com.guildban.GuildBanPlugin;
import com.guildban.ban.BanSource;
import com.guildban.ban.BanSources;
import com.guildban.ban.BannedPlayer;
import com.guildban.config.Settings;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 扫描本服的封禁名单，重建 JSON 载荷，必要时推送到主动模式接收端。
 *
 * <p>这个任务跑在"全局区域线程"（也就是传统意义上的主线程），
 * 因为读取 Bukkit 的封禁表不是线程安全的；网络推送再切到异步线程。</p>
 */
public final class LocalBanScanTask implements Runnable {

    private final GuildBanPlugin plugin;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public LocalBanScanTask(GuildBanPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        Settings settings = plugin.settings();
        if (!settings.localScanEnabled) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            Map<UUID, BannedPlayer> collected = new HashMap<>();
            boolean sourceFailed = false;
            for (BanSource source : BanSources.createAll(plugin.getServer(), settings)) {
                try {
                    source.collect().forEach(collected::putIfAbsent);
                } catch (Throwable t) {
                    sourceFailed = true;
                    // 第三方插件没装好 / 数据库不可用时不要拖垮整个扫描
                    plugin.getLogger().warning("Ban source " + source.name() + " failed: " + t);
                }
            }

            if (sourceFailed && collected.isEmpty()) {
                // 来源不可用时无法确认全服已解封，保留上次结果并在下一轮重试。
                return;
            }
            boolean changed = plugin.cache().setLocalBans(collected);
            if (changed) {
                plugin.getLogger().info("Local ban-list updated: " + collected.size() + " player(s)");
                try {
                    plugin.cache().save();
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Failed saving banlist.json: " + e.getMessage());
                }
                plugin.publishActiveMode();
            }
        } finally {
            running.set(false);
        }
    }
}
