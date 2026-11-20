package com.guildban.net;

import com.guildban.GuildBanPlugin;
import com.guildban.config.Settings;
import com.guildban.util.Http;

import java.time.Duration;
import java.util.Map;

/**
 * 主动模式：把本服名单 POST 到你自己搭的接收端。
 *
 * <p>适合"两台服务器互相看不到对方端口"的场景（比如都在 NAT 后面）。
 * 接收端只需要记录 {@code list} 字段，再提供给别的服务器读取即可。</p>
 */
public final class ActivePublisher {

    private final GuildBanPlugin plugin;

    public ActivePublisher(GuildBanPlugin plugin) {
        this.plugin = plugin;
    }

    /** 在异步线程里推送，不阻塞主线程。 */
    public void publishAsync() {
        Settings settings = plugin.settings();
        if (!settings.activeModeEnabled || settings.activeModeUrl.isBlank()) {
            return;
        }
        plugin.getServer().getAsyncScheduler().runNow(plugin, task -> publish());
    }

    private void publish() {
        Settings settings = plugin.settings();
        String payload = plugin.cache().payload();
        try {
            int status = Http.postForm(settings.activeModeUrl,
                    Map.of("list", payload, "secret", settings.activeModeSecret),
                    Duration.ofMillis(settings.readTimeoutMillis));
            if (status != 200) {
                plugin.getLogger().warning("Active mode upload rejected with HTTP " + status);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            plugin.getLogger().warning("Active mode upload failed: " + e.getMessage());
        }
    }
}
