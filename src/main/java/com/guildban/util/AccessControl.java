package com.guildban.util;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 控制"谁能拉取我们的封禁名单"以及"多久能拉一次"。
 *
 * <p>名单本身是公开的（只是加了密），但为了防止被恶意刷接口 / 被 DDoS 放大利用，
 * 默认对同一 IP 限制最小请求间隔。</p>
 */
public final class AccessControl {

    /** 记录每个来源 IP 上次成功访问的时间（秒级时间戳）。 */
    private final Map<String, Long> lastAccess = new ConcurrentHashMap<>();

    private final boolean enabled;
    private final boolean whitelistEnabled;
    private final boolean blacklistEnabled;
    private final long minIntervalSeconds;
    private final java.util.List<String> whitelist;
    private final java.util.List<String> blacklist;

    public AccessControl(boolean enabled, boolean whitelistEnabled, java.util.List<String> whitelist,
                         boolean blacklistEnabled, java.util.List<String> blacklist, double minIntervalMinutes) {
        this.enabled = enabled;
        this.whitelistEnabled = whitelistEnabled;
        this.whitelist = whitelist == null ? java.util.List.of() : whitelist;
        this.blacklistEnabled = blacklistEnabled;
        this.blacklist = blacklist == null ? java.util.List.of() : blacklist;
        this.minIntervalSeconds = Math.max(0L, Math.round(minIntervalMinutes * 60.0));
    }

    /** 默认策略：不开启访问控制。 */
    public static AccessControl permissive() {
        return new AccessControl(false, false, java.util.List.of(), false, java.util.List.of(), 0);
    }

    public boolean canAccess(String host) {
        if (!enabled) {
            return true;
        }
        if (whitelistEnabled && whitelist.contains(host)) {
            return true;
        }
        if (blacklistEnabled && (blacklist.contains(host) || blacklist.contains("*"))) {
            return false;
        }
        return checkFrequency(host);
    }

    private boolean checkFrequency(String host) {
        if (minIntervalSeconds <= 0L) {
            return true;
        }
        long now = System.currentTimeMillis() / 1000L;
        Long previous = lastAccess.put(host, now);
        return previous == null || now - previous >= minIntervalSeconds;
    }

    /** 热重载时清空频率记录，避免旧数据影响新配置。 */
    public void reset() {
        lastAccess.clear();
    }
}
