package com.guildban.listener;

import com.guildban.GuildBanPlugin;
import com.guildban.config.Messages;
import com.guildban.config.Settings;
import com.guildban.core.BanListCache;
import com.guildban.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;

import java.util.List;
import java.util.UUID;

/**
 * 登录拦截：玩家如果被足够多的"友服"封禁，就警告 / 拒绝登录。
 *
 * <p>用 {@link PlayerLoginEvent}（而不是 {@code AsyncPlayerPreLoginEvent}），
 * 因为通知管理员需要用到权限和在线玩家列表，这些只有在登录事件阶段才可用。</p>
 *
 * <p>26.x 起 Paper 把 {@code PlayerLoginEvent} 标记为过时，改推
 * {@code io.papermc.paper.connection.PlayerConnectionValidateLoginEvent}；
 * 后者只暴露连接与档案、拿不到权限，所以这里暂时保留旧事件，
 * 行为等价且 26.2 仍然会正常触发。</p>
 */
@SuppressWarnings("deprecation")
public final class LoginBlocker implements Listener {

    private final GuildBanPlugin plugin;

    public LoginBlocker(GuildBanPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onLogin(PlayerLoginEvent event) {
        Settings settings = plugin.settings();
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        if (settings.uuidWhitelist.contains(uuid.toString())) {
            return;
        }
        // 有 guildban.ignore 权限的普通玩家直接放行；OP 由 IgnoreOP 单独控制
        if (!player.isOp() && player.hasPermission("guildban.ignore")) {
            return;
        }

        int count = plugin.cache().count(uuid);
        if (count <= 0) {
            return;
        }

        boolean bypass = settings.ignoreOp && player.isOp();

        if (settings.warnThreshold > 0 && count >= settings.warnThreshold) {
            notifyStaff(settings, player, uuid, count, bypass);
        }

        if (settings.banThreshold > 0 && count >= settings.banThreshold) {
            if (bypass) {
                plugin.getLogger().info("Ignored OP: " + player.getName()
                        + " (banned by " + count + " server(s))");
                return;
            }
            event.disallow(PlayerLoginEvent.Result.KICK_BANNED, buildKickMessage(settings, uuid, count));
        }
    }

    /**
     * 踢出界面的文案：一句主文案 + 一句尾注。
     *
     * <p>主文案用被"第一条有理由"的来源：{@code 你因「理由」被 服务器 封禁，无法进入本服。}
     * 被多台服务器封禁时，服务器后面补 {@code 等 N 个服务器}。</p>
     */
    private Component buildKickMessage(Settings settings, UUID uuid, int count) {
        Messages messages = settings.messages;

        List<BanListCache.RemoteBan> sources = plugin.cache().sources(uuid);
        BanListCache.RemoteBan primary = sources.isEmpty() ? null : sources.get(0);
        if (primary != null) {
            for (BanListCache.RemoteBan source : sources) {
                if (source.reason() != null && !source.reason().isBlank()) {
                    primary = source;
                    break;
                }
            }
        }

        String reason = primary == null || primary.reason() == null || primary.reason().isBlank()
                ? "未填写理由"
                : sanitize(primary.reason());
        String server = primary == null ? "其他服务器" : primary.server();
        if (count > 1) {
            server = server + " 等 " + count + " 个服务器";
        }

        String mainTemplate = messages.raw("KickMessage",
                "&c你因「&f{reason}&c」被 &b{server}&c 封禁，无法进入本服。");
        String main = mainTemplate
                .replace("{reason}", reason)
                .replace("{server}", server)
                .replace("{count}", String.valueOf(count))
                .replace("{player}", "")
                .replace("{uuid}", uuid.toString());
        String footer = messages.raw("KickFooter", "&7如有疑问，请联系以上服务器管理员");

        return Text.legacy(main).append(Component.newline()).append(Text.legacy(footer));
    }

    /** 理由来自别的服务器，去掉颜色代码并截断，避免把对方写的 &c 带进踢出界面。 */
    private static String sanitize(String reason) {
        String cleaned = reason.replace('&', ' ').replace('§', ' ').replace('\n', ' ').trim();
        return cleaned.length() <= 60 ? cleaned : cleaned.substring(0, 60) + "…";
    }

    private void notifyStaff(Settings settings, Player player, UUID uuid, int count, boolean bypass) {
        Messages messages = settings.messages;
        String template = messages.raw("WarningMessage",
                "&bGuildBan &3&l> &e警告：玩家 {player}({uuid}) 已被 {number} 个服务器封禁。");
        String plain = template
                .replace("{player}", player.getName())
                .replace("{uuid}", uuid.toString())
                .replace("{number}", String.valueOf(count));

        plugin.getLogger().warning(plain.replace('&', '§'));

        if (bypass) {
            return;
        }

        Component rendered = messages.line(plain);
        List<Player> online = List.copyOf(plugin.getServer().getOnlinePlayers());
        for (Player viewer : online) {
            if (viewer.getUniqueId().equals(uuid)) {
                continue;
            }
            boolean staff = viewer.hasPermission("guildban.getnotified") || viewer.hasPermission("guildban.admin");
            if (settings.broadcastWarning || staff) {
                viewer.sendMessage(rendered);
            }
        }
    }
}
