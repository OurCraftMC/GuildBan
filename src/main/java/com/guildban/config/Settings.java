package com.guildban.config;

import com.guildban.util.AccessControl;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * config.yml 的不可变快照。
 *
 * <p>插件启动 / 执行 {@code /gban reload} 时整体重建一次，
 * 之后所有逻辑只读这个对象，避免运行中配置"变一半"的问题。</p>
 */
public final class Settings {

    /** 配置结构版本；与 config.yml 顶部的 ConfigVersion 对应。 */
    public static final int CONFIG_VERSION = 10;

    public final int configVersion;

    // ---- 广播（把本服名单分享出去） ----
    public final boolean broadcastEnabled;
    public final boolean viaPingEnabled;
    public final boolean activeModeEnabled;
    public final String activeModeUrl;
    public final String activeModeSecret;

    // ---- 订阅（从别的服拉取名单） ----
    public final List<Subscription> subscriptions;
    public final double subscriptionPeriodMinutes;
    public final int connectTimeoutMillis;
    public final int readTimeoutMillis;

    // ---- 本地封禁扫描 ----
    public final boolean localScanEnabled;
    public final double localScanPeriodMinutes;
    public final List<String> excludeReasonKeywords;

    // ---- 登录拦截 ----
    public final int warnThreshold;
    public final int banThreshold;
    public final boolean ignoreOp;
    public final boolean broadcastWarning;
    public final List<String> uuidWhitelist;

    // ---- 访问控制 ----
    public final AccessControl accessControl;

    public final Messages messages;

    private Settings(FileConfiguration cfg) {
        this.configVersion = cfg.getInt("ConfigVersion", -1);

        this.broadcastEnabled = cfg.getBoolean("Settings.Broadcast.Enabled", true);
        this.viaPingEnabled = cfg.getBoolean("Settings.Broadcast.ViaServerListPing.Enabled", true);
        this.activeModeEnabled = cfg.getBoolean("Settings.Broadcast.ActiveMode.Enabled", false);
        this.activeModeUrl = cfg.getString("Settings.Broadcast.ActiveMode.PostUrl", "");
        this.activeModeSecret = cfg.getString("Settings.Broadcast.ActiveMode.PostSecret", "");

        this.subscriptionPeriodMinutes = Math.max(0.05, cfg.getDouble("Settings.Tasks.SubscriptionRefreshPeriod", 10.0));
        this.connectTimeoutMillis = Math.max(500, cfg.getInt("Settings.Tasks.SubscriptionGetConnectTimeout", 5000));
        this.readTimeoutMillis = Math.max(500, cfg.getInt("Settings.Tasks.SubscriptionGetReadTimeout", 5000));
        this.localScanPeriodMinutes = Math.max(0.05, cfg.getDouble("Settings.Tasks.LocalBanListRefreshPeriod", 1.0));
        this.localScanEnabled = broadcastEnabled || activeModeEnabled;

        List<String> excludes = cfg.getStringList("Settings.Broadcast.ExcludeIfReasonContain");
        this.excludeReasonKeywords = excludes == null ? List.of() : new ArrayList<>(excludes);

        this.warnThreshold = cfg.getInt("Settings.WarnThreshold", 1);
        this.banThreshold = cfg.getInt("Settings.BanThreshold", 1);
        this.ignoreOp = cfg.getBoolean("Settings.IgnoreOP", true);
        this.broadcastWarning = cfg.getBoolean("Settings.BroadcastWarning", false);

        List<String> whitelist = cfg.getStringList("UUIDWhitelist");
        this.uuidWhitelist = whitelist == null ? List.of() : new ArrayList<>(whitelist);

        boolean acEnabled = cfg.getBoolean("Settings.Broadcast.AccessControl.Enabled", true);
        boolean blacklistEnabled = cfg.getBoolean("Settings.Broadcast.AccessControl.Blacklist.Enabled", false);
        boolean whitelistEnabled = cfg.getBoolean("Settings.Broadcast.AccessControl.Whitelist.Enabled", true);
        this.accessControl = new AccessControl(
                acEnabled,
                whitelistEnabled,
                cfg.getStringList("Settings.Broadcast.AccessControl.Whitelist.IPList"),
                blacklistEnabled,
                cfg.getStringList("Settings.Broadcast.AccessControl.Blacklist.IPList"),
                cfg.getDouble("Settings.Broadcast.AccessControl.MinPeriodPerServer", 1.0));

        this.subscriptions = readSubscriptions(cfg);
        this.messages = new Messages(cfg);
    }

    public static Settings load(FileConfiguration cfg) {
        return new Settings(cfg);
    }

    private static List<Subscription> readSubscriptions(FileConfiguration cfg) {
        List<Subscription> result = new ArrayList<>();
        ConfigurationSection section = cfg.getConfigurationSection("Subscription");
        if (section == null) {
            return result;
        }
        for (String key : section.getKeys(false)) {
            String host = cfg.getString("Subscription." + key + ".Host", "");
            if (host == null || host.isBlank()) {
                continue;
            }
            int port = cfg.getInt("Subscription." + key + ".Port", 25565);
            result.add(new Subscription(host, port));
        }
        return List.copyOf(result);
    }

    /** 该封禁理由是否应该被忽略（不参与共享）。 */
    public boolean shouldIgnoreReason(String reason) {
        if (reason == null || excludeReasonKeywords.isEmpty()) {
            return false;
        }
        String lower = reason.toLowerCase(Locale.ROOT);
        for (String keyword : excludeReasonKeywords) {
            if (!keyword.isBlank() && lower.contains(keyword.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }
}
