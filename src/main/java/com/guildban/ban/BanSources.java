package com.guildban.ban;

import com.guildban.config.Settings;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.List;

/**
 * 根据服务端实际装了什么插件，组装出要扫描的名单来源。
 */
public final class BanSources {

    private BanSources() {
    }

    public static List<BanSource> createAll(Server server, Settings settings) {
        List<BanSource> sources = new ArrayList<>();
        sources.add(new VanillaBanSource(server, settings));

        if (server.getPluginManager().isPluginEnabled("LiteBans")) {
            sources.add(new LiteBansBanSource(settings));
        }
        if (server.getPluginManager().isPluginEnabled("AdvancedBan")) {
            sources.add(new AdvancedBanBanSource(settings));
        }
        return sources;
    }
}
