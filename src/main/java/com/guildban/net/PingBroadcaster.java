package com.guildban.net;

import com.guildban.GuildBanPlugin;
import com.guildban.config.Settings;
import com.guildban.util.Text;
import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.destroystokyo.paper.network.StatusClient;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.net.InetSocketAddress;

/**
 * 通过"服务器列表 Ping"把加密名单发出去。
 *
 * <p>只有虚拟主机名为 {@code GUILDBAN} 的 ping 才会被替换成名单，
 * 普通玩家在多人游戏列表里看到的 MOTD 完全不受影响。</p>
 */
public final class PingBroadcaster implements Listener {

    private final GuildBanPlugin plugin;

    public PingBroadcaster(GuildBanPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onServerListPing(PaperServerListPingEvent event) {
        Settings settings = plugin.settings();
        if (!settings.broadcastEnabled || !settings.viaPingEnabled) {
            return;
        }

        StatusClient client = event.getClient();
        InetSocketAddress virtualHost = client.getVirtualHost();
        if (virtualHost == null || !ServerPingClient.VIRTUAL_HOST.equalsIgnoreCase(virtualHost.getHostString())) {
            return;
        }

        String remoteIp = client.getAddress() == null ? "" : client.getAddress().getHostString();
        if (!settings.accessControl.canAccess(remoteIp)) {
            // 被拉黑的来源：直接当作服务器离线，连响应都不给
            event.setCancelled(true);
            return;
        }

        String payload = plugin.cache().payload();
        if (payload.isEmpty()) {
            // 还没有扫描到本地名单，返回一个占位内容，避免对方把空 MOTD 当成"名单为空"
            event.motd(Text.plain(""));
            return;
        }
        event.motd(Text.plain(payload));
    }
}
