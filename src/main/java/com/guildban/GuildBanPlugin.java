package com.guildban;

import com.guildban.command.GuildBanCommand;
import com.guildban.config.Settings;
import com.guildban.config.Subscription;
import com.guildban.core.BanListCache;
import com.guildban.listener.LoginBlocker;
import com.guildban.net.ActivePublisher;
import com.guildban.net.PingBroadcaster;
import com.guildban.net.SubscriptionPoller;
import com.guildban.task.LocalBanScanTask;
import com.guildban.util.Http;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * GuildBan 主类 —— 面向 Paper / Minecraft 26.2+（Java 25）。
 *
 * <p>职责只有三件事：读配置、把各个组件接起来、管好它们的生命周期。
 * 真正的业务在 {@code net} / {@code task} / {@code listener} 里。</p>
 */
public final class GuildBanPlugin extends JavaPlugin {

    private volatile Settings settings;
    private BanListCache cache;
    private SubscriptionPoller poller;
    private LocalBanScanTask scanner;
    private ActivePublisher publisher;

    private ScheduledTask scanHandle;
    private ScheduledTask pollHandle;

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadConfig();

        this.cache = new BanListCache(getDataFolder().toPath().resolve("banlist.json"));
        this.cache.load();
        applySettings();

        this.publisher = new ActivePublisher(this);
        this.poller = new SubscriptionPoller(this);
        this.scanner = new LocalBanScanTask(this);

        getServer().getPluginManager().registerEvents(new LoginBlocker(this), this);
        getServer().getPluginManager().registerEvents(new PingBroadcaster(this), this);

        PluginCommand command = Objects.requireNonNull(getCommand("gban"), "plugin.yml 缺少 gban 命令");
        GuildBanCommand executor = new GuildBanCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);

        if (settings.configVersion != Settings.CONFIG_VERSION) {
            getLogger().warning("配置版本为 " + settings.configVersion + "，当前插件使用 "
                    + Settings.CONFIG_VERSION + "。建议备份后删除 plugins/GuildBan/config.yml 重新生成。");
        }

        startServices();
        logSummary();
    }

    @Override
    public void onDisable() {
        stopServices();
        if (cache != null) {
            try {
                cache.save();
            } catch (RuntimeException e) {
                getLogger().warning("保存 banlist.json 失败：" + e.getMessage());
            }
        }
        getLogger().info("GuildBan 已卸载。");
    }

    /** 重载配置：停掉所有后台服务 → 重新读 config.yml → 重新启动。 */
    public void reloadEverything() {
        stopServices();
        reloadConfig();
        applySettings();
        startServices();
        logSummary();
    }

    private void applySettings() {
        Settings next = Settings.load(getConfig());
        if (cache.setSubscriptions(next.subscriptions)) {
            try {
                cache.save();
            } catch (java.io.UncheckedIOException e) {
                getLogger().warning("保存清理后的 banlist.json 失败：" + e.getMessage());
            }
        }
        settings = next;
    }

    private void startServices() {
        long scanTicks = Math.max(20L, Math.round(settings.localScanPeriodMinutes * 60.0 * 20.0));
        scanHandle = getServer().getGlobalRegionScheduler()
                .runAtFixedRate(this, task -> scanner.run(), 20L, scanTicks);

        long pollMillis = Math.max(1000L, Math.round(settings.subscriptionPeriodMinutes * 60_000.0));
        pollHandle = getServer().getAsyncScheduler()
                .runAtFixedRate(this, task -> poller.run(), pollMillis, pollMillis, TimeUnit.MILLISECONDS);
    }

    private void stopServices() {
        if (scanHandle != null) {
            scanHandle.cancel();
            scanHandle = null;
        }
        if (pollHandle != null) {
            pollHandle.cancel();
            pollHandle = null;
        }
    }

    private void logSummary() {
        getLogger().info("----- GuildBan -----");
        getLogger().info("对外分享: " + onOff(settings.broadcastEnabled)
                + " | Ping 分发: " + onOff(settings.broadcastEnabled && settings.viaPingEnabled)
                + " | 主动上传: " + onOff(settings.activeModeEnabled));
        getLogger().info("订阅服务器: " + settings.subscriptions.size()
                + " | 已缓存他服封禁: " + cache.remoteBanCount() + " 人");
        getLogger().info("警告阈值: " + settings.warnThreshold + " | 拦截阈值: " + settings.banThreshold);
        if (!getServer().getOnlineMode()) {
            getLogger().warning("本服 online-mode=false（离线模式）。GuildBan 面向正版服务器设计，"
                    + "离线服之间按名字算出的 UUID 可能与别服不一致，名单会同步但可能对不上人。");
        }
    }

    private static String onOff(boolean value) {
        return value ? "开" : "关";
    }

    // ------------------------------------------------------------------
    // 给命令 / 任务用的小工具
    // ------------------------------------------------------------------

    /**
     * 在主线程调用：不联网就能确定的 UUID。
     *
     * <p>顺序：UUID 字符串 → 在线玩家 → 封禁表里同名的玩家 → 离线模式下的名称派生。
     * 全都确定不了（正版服 + 玩家从未进过服）时返回 {@code null}，
     * 由调用方再走 {@link #lookupMojangUuid} 联网查询。</p>
     */
    public UUID resolveLocalUuid(String input) {
        try {
            return UUID.fromString(input);
        } catch (IllegalArgumentException ignored) {
            // 不是 UUID，继续按名字找
        }

        org.bukkit.entity.Player online = getServer().getPlayerExact(input);
        if (online != null) {
            return online.getUniqueId();
        }

        for (org.bukkit.OfflinePlayer banned : getServer().getBannedPlayers()) {
            String name = banned.getName();
            if (name != null && name.equalsIgnoreCase(input) && banned.getUniqueId() != null) {
                return banned.getUniqueId();
            }
        }

        // 玩家来玩过的话，服务端本地 usercache 里就有，不用联网也能查到
        org.bukkit.OfflinePlayer cached = getServer().getOfflinePlayerIfCached(input);
        if (cached != null && cached.getUniqueId() != null) {
            return cached.getUniqueId();
        }

        if (!getServer().getOnlineMode()) {
            // 离线服：UUID 是按名字算出来的，本地就能确定
            return offlineUuid(input);
        }
        return null;
    }

    /** 在异步线程调用：按正版名去 Mojang 查 UUID，失败返回 {@code null}。 */
    public UUID lookupMojangUuid(String name) {
        try {
            String url = "https://api.mojang.com/users/profiles/minecraft/"
                    + URLEncoder.encode(name, StandardCharsets.UTF_8);
            String body = Http.get(url, Duration.ofSeconds(8));
            JsonObject object = JsonParser.parseString(body).getAsJsonObject();
            String dashed = object.get("id").getAsString().replaceFirst(
                    "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}+)",
                    "$1-$2-$3-$4-$5");
            return UUID.fromString(dashed);
        } catch (Exception e) {
            return null;
        }
    }

    /** 离线模式下的 UUID 规则，与 Minecraft 服务端一致。 */
    public static UUID offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public void addSubscription(Subscription subscription) {
        String key = "server_" + System.currentTimeMillis();
        getConfig().set("Subscription." + key + ".Host", subscription.host());
        getConfig().set("Subscription." + key + ".Port", subscription.port());
        saveConfig();
        reloadEverything();
    }

    /**
     * 把一条提示发到在线管理员（有 guildban.admin / getnotified 权限的人）的聊天框。
     *
     * <p>运行期的小故障（拉不到对端、数据异常）只走这里，不刷控制台；
     * 控制台只留 {@code FINE} 级日志，需要排障时调高日志级别即可。</p>
     */
    public void notifyAdmins(String legacyText) {
        if (legacyText == null || legacyText.isBlank()) {
            return;
        }
        getServer().getGlobalRegionScheduler().execute(this, () -> {
            String text = legacyText.replace('&', '§');
            for (org.bukkit.entity.Player player : getServer().getOnlinePlayers()) {
                if (player.hasPermission("guildban.admin") || player.hasPermission("guildban.getnotified")) {
                    player.sendMessage(text);
                }
            }
        });
    }

    /**
     * 删除一条订阅（按 {@code 域名[:端口]}）。
     *
     * @return 是否真的删掉了一条订阅
     */
    public boolean removeSubscription(String input) {
        if (input == null || input.isBlank()) {
            return false;
        }
        String name = input.trim();

        org.bukkit.configuration.ConfigurationSection section =
                getConfig().getConfigurationSection("Subscription");
        if (section == null) {
            return false;
        }

        // 按地址匹配
        String host = name;
        int port = -1;
        int colon = name.lastIndexOf(':');
        if (colon > 0) {
            try {
                port = Integer.parseInt(name.substring(colon + 1));
                host = name.substring(0, colon);
            } catch (NumberFormatException ignored) {
                port = -1;
            }
        }

        for (String key : section.getKeys(false)) {
            String listedHost = getConfig().getString("Subscription." + key + ".Host", "");
            int listedPort = getConfig().getInt("Subscription." + key + ".Port", 25565);
            if (host.equalsIgnoreCase(listedHost) && (port == -1 || port == listedPort)) {
                getConfig().set("Subscription." + key, null);
                saveConfig();
                reloadEverything();
                return true;
            }
        }
        return false;
    }

    public void addWhitelist(UUID uuid) {
        List<String> whitelist = new java.util.ArrayList<>(getConfig().getStringList("UUIDWhitelist"));
        String value = uuid.toString();
        if (!whitelist.contains(value)) {
            whitelist.add(value);
            getConfig().set("UUIDWhitelist", whitelist);
            saveConfig();
            reloadEverything();
        }
    }

    public void removeWhitelist(UUID uuid) {
        List<String> whitelist = new java.util.ArrayList<>(getConfig().getStringList("UUIDWhitelist"));
        if (whitelist.remove(uuid.toString())) {
            getConfig().set("UUIDWhitelist", whitelist);
            saveConfig();
            reloadEverything();
        }
    }

    /** 由命令调用：修改拉取间隔（分钟）并立刻生效。 */
    public void setSubscriptionPeriod(long minutes) {
        getConfig().set("Settings.Tasks.SubscriptionRefreshPeriod", (double) minutes);
        saveConfig();
        reloadEverything();
    }

    /**
     * 由 {@code /gban interval} 调用：立刻把所有订阅拉一遍，结果回到主线程再回调。
     *
     * @param onMain (成功台数, 订阅总台数)
     */
    public void pullNow(java.util.function.BiConsumer<Integer, Integer> onMain) {
        int total = settings.subscriptions.size();
        if (total == 0) {
            onMain.accept(0, 0);
            return;
        }
        getServer().getAsyncScheduler().runNow(this, task -> {
            int success = poller.collectOnce();
            getServer().getGlobalRegionScheduler()
                    .execute(this, () -> onMain.accept(Math.max(0, success), total));
        });
    }

    /** 由扫描任务调用：把最新名单推到主动模式接收端。 */
    public void publishActiveMode() {
        if (settings.activeModeEnabled && publisher != null) {
            publisher.publishAsync();
        }
    }

    public Settings settings() {
        return settings;
    }

    public BanListCache cache() {
        return cache;
    }
}
