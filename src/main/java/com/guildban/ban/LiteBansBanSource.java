package com.guildban.ban;

import com.guildban.config.Settings;

import java.lang.reflect.Method;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * LiteBans 兼容层。
 *
 * <p>LiteBans 的 API 并不发布到公共 Maven 仓库，所以这里用反射调用
 * {@code litebans.api.Database}，插件没装时不会抛 {@code NoClassDefFoundError}。</p>
 */
public final class LiteBansBanSource implements BanSource {

    private final Settings settings;

    public LiteBansBanSource(Settings settings) {
        this.settings = settings;
    }

    @Override
    public String name() {
        return "LiteBans";
    }

    @Override
    public Map<UUID, BannedPlayer> collect() throws Exception {
        Map<UUID, BannedPlayer> result = new HashMap<>();

        Class<?> databaseClass = Class.forName("litebans.api.Database");
        Object database = databaseClass.getMethod("get").invoke(null);
        if (database == null) {
            return result;
        }

        Method prepare = databaseClass.getMethod("prepareStatement", String.class);
        Method isPlayerBanned = findIsPlayerBanned(databaseClass);

        try (PreparedStatement statement = (PreparedStatement) prepare.invoke(database, "SELECT * FROM {bans}");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                String reason = rows.getString("reason");
                if (settings.shouldIgnoreReason(reason)) {
                    continue;
                }
                UUID uuid;
                try {
                    uuid = UUID.fromString(rows.getString("uuid"));
                } catch (RuntimeException e) {
                    continue;
                }
                // 只统计"当前仍生效"的封禁（临时封禁过期后应自动从名单消失）
                if (isPlayerBanned != null && !(Boolean) isPlayerBanned.invoke(database, uuid, null)) {
                    continue;
                }
                result.putIfAbsent(uuid, new BannedPlayer(uuid, optionalString(rows, "name"),
                        reason == null ? "" : reason));
            }
        }
        return result;
    }

    /** 不同版本的 LiteBans 列名不完全一致，取不到就返回空串。 */
    static String optionalString(ResultSet rows, String column) {
        try {
            String value = rows.getString(column);
            return value == null ? "" : value;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static Method findIsPlayerBanned(Class<?> databaseClass) {
        for (Method method : databaseClass.getMethods()) {
            if (method.getName().equals("isPlayerBanned") && method.getParameterCount() == 2) {
                return method;
            }
        }
        return null;
    }
}
