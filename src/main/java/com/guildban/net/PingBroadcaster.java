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
 * 通过服务器列表 Ping 发布本服封禁名单。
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

        InetSocketAddress remote = client.getAddress();
        if (!settings.accessControl.canAccess(remote == null ? null : remote.getAddress())) {
            event.setCancelled(true);
            return;
        }

        // 首次扫描前返回空文本；已确认的空名单会返回 JSON 数组 []。
        event.motd(Text.plain(plugin.cache().payload()));
    }
}
