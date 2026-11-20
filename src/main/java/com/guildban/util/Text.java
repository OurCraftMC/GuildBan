package com.guildban.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * 把配置文件里的 {@code &a} / {@code §a} 颜色代码转成 Adventure 组件。
 *
 * <p>Paper 26.x 的聊天 API 已经完全基于 Adventure，{@code ChatColor} 属于历史遗留。
 * 为了不改动配置文件的写法，这里统一在"读取时"转换。</p>
 */
public final class Text {

    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.legacyAmpersand();

    private Text() {
    }

    /** 支持 {@code &} 与 {@code §} 两种前缀的彩色文本。 */
    public static Component legacy(String raw) {
        if (raw == null) {
            return Component.empty();
        }
        return AMPERSAND.deserialize(raw.replace('§', '&'));
    }

    /** 纯文本组件（用于封禁名单这类不能带颜色代码的载荷）。 */
    public static Component plain(String raw) {
        return Component.text(raw == null ? "" : raw);
    }
}
