package com.guildban.ban;

import com.guildban.config.Settings;

import java.lang.reflect.Method;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * AdvancedBan 兼容层（反射调用，理由同 {@link LiteBansBanSource}）。
 */
public final class AdvancedBanBanSource implements BanSource {

    private final Settings settings;

    public AdvancedBanBanSource(Settings settings) {
        this.settings = settings;
    }

    @Override
    public String name() {
        return "AdvancedBan";
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Map<UUID, BannedPlayer> collect() throws Exception {
        Map<UUID, BannedPlayer> result = new HashMap<>();

        Class<?> managerClass = Class.forName("me.leoko.advancedban.manager.DatabaseManager");
        Object manager = managerClass.getMethod("get").invoke(null);
        if (manager == null) {
            return result;
        }

        Class<?> queryClass = Class.forName("me.leoko.advancedban.utils.SQLQuery");
        Object query = Enum.valueOf((Class<? extends Enum>) queryClass, "SELECT_ALL_PUNISHMENTS");
        Object raw = managerClass.getMethod("executeResultStatement", queryClass).invoke(manager, query);
        if (!(raw instanceof ResultSet rows)) {
            return result;
        }

        try (rows) {
            while (rows.next()) {
                String reason = rows.getString("reason");
                if (settings.shouldIgnoreReason(reason)) {
                    continue;
                }
                String uuidText = rows.getString("uuid");
                try {
                    UUID uuid = parseUuid(uuidText);
                    result.putIfAbsent(uuid, new BannedPlayer(uuid,
                            LiteBansBanSource.optionalString(rows, "name"),
                            reason == null ? "" : reason));
                } catch (RuntimeException ignored) {
                    // 单条坏数据跳过
                }
            }
        }
        return result;
    }

    /** AdvancedBan 在部分版本里去掉了 UUID 中的短横线。 */
    private static UUID parseUuid(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("null uuid");
        }
        if (raw.contains("-")) {
            return UUID.fromString(raw);
        }
        String dashed = raw.replaceFirst(
                "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}+)",
                "$1-$2-$3-$4-$5");
        return UUID.fromString(dashed);
    }
}
