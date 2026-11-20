package com.guildban.ban;

import com.guildban.config.Settings;
import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.ban.BanListType;
import org.bukkit.BanEntry;
import org.bukkit.Server;
import org.bukkit.ban.ProfileBanList;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端自带的封禁名单（{@code banned-players.json}）。
 *
 * <p>用的是 26.x 的 {@link BanListType#PROFILE}：按玩家档案封禁，
 * 比老的"按名字封禁"更准确 —— 玩家改名后依然认得出。</p>
 */
public final class VanillaBanSource implements BanSource {

    private final Server server;
    private final Settings settings;

    public VanillaBanSource(Server server, Settings settings) {
        this.server = server;
        this.settings = settings;
    }

    @Override
    public String name() {
        return "Vanilla";
    }

    @Override
    public Map<UUID, BannedPlayer> collect() {
        Map<UUID, BannedPlayer> result = new HashMap<>();
        ProfileBanList banList = server.getBanList(BanListType.PROFILE);

        for (BanEntry<? super PlayerProfile> entry : banList.getEntries()) {
            if (!(entry.getBanTarget() instanceof PlayerProfile profile)) {
                continue;
            }
            UUID uuid = profile.getId();
            if (uuid == null) {
                continue;
            }
            String reason = entry.getReason();
            if (settings.shouldIgnoreReason(reason)) {
                continue;
            }
            String playerName = profile.getName() == null ? "" : profile.getName();
            result.putIfAbsent(uuid, new BannedPlayer(uuid, playerName, reason == null ? "" : reason));
        }
        return result;
    }
}
