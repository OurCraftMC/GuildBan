package com.guildban.util;

import java.net.InetAddress;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 控制"谁能拉取我们的封禁名单"以及"多久能拉一次"。
 *
 * <p>按实际连接的 IP 检查名单，对允许的来源执行最小请求间隔。</p>
 */
public final class AccessControl {

    /** 记录每个来源 IP 上次成功访问的时间（秒级时间戳）。 */
    private final Map<InetAddress, Long> lastAccess = new HashMap<>();

    private final boolean enabled;
    private final boolean whitelistEnabled;
    private final boolean blacklistEnabled;
    private final long minIntervalSeconds;
    private final Set<String> whitelist;
    private final Set<String> blacklist;

    public AccessControl(boolean enabled, boolean whitelistEnabled, List<String> whitelist,
                         boolean blacklistEnabled, List<String> blacklist, double minIntervalMinutes) {
        this.enabled = enabled;
        this.whitelistEnabled = whitelistEnabled;
        this.whitelist = normalize(whitelist);
        this.blacklistEnabled = blacklistEnabled;
        this.blacklist = normalize(blacklist);
        this.minIntervalSeconds = Math.max(0L, Math.round(minIntervalMinutes * 60.0));
    }

    /** 默认策略：不开启访问控制。 */
    public static AccessControl permissive() {
        return new AccessControl(false, false, List.of(), false, List.of(), 0);
    }

    private static Set<String> normalize(List<String> entries) {
        Set<String> rules = new HashSet<>();
        if (entries != null) {
            for (String entry : entries) {
                String rule = entry.trim();
                if ("localhost".equalsIgnoreCase(rule)) {
                    rules.add("localhost");
                } else if ("*".equals(rule)) {
                    rules.add(rule);
                } else {
                    try {
                        rules.add(InetAddress.ofLiteral(rule).getHostAddress());
                    } catch (IllegalArgumentException ignored) {
                        // IPList 只使用 IP 字面量，不通过 DNS 解析来源。
                    }
                }
            }
        }
        return rules;
    }

    private static boolean matches(Set<String> rules, InetAddress peer) {
        return rules.contains(peer.getHostAddress()) || (peer.isLoopbackAddress() && rules.contains("localhost"));
    }

    public boolean canAccess(InetAddress peer) {
        if (!enabled) {
            return true;
        }
        if (peer == null) {
            return false;
        }
        if (whitelistEnabled) {
            if (!matches(whitelist, peer)) {
                return false;
            }
        } else if (blacklistEnabled && (blacklist.contains("*") || matches(blacklist, peer))) {
            return false;
        }
        return checkFrequency(peer);
    }

    private synchronized boolean checkFrequency(InetAddress peer) {
        if (minIntervalSeconds <= 0L) {
            return true;
        }
        long now = System.currentTimeMillis() / 1000L;
        Long previous = lastAccess.get(peer);
        if (previous != null && now - previous < minIntervalSeconds) {
            return false;
        }
        lastAccess.put(peer, now);
        return true;
    }

    /** 热重载时清空频率记录，避免旧数据影响新配置。 */
    public synchronized void reset() {
        lastAccess.clear();
    }
}
