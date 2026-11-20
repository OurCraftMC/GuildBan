package com.guildban.ban;

import java.util.UUID;

/**
 * 一条封禁记录：玩家 UUID、玩家名（可能为空）、封禁理由。
 *
 * @param uuid       玩家 UUID
 * @param playerName 玩家名（来自封禁档案，取不到时为空字符串）
 * @param reason     封禁理由（可能为空字符串）
 */
public record BannedPlayer(UUID uuid, String playerName, String reason) {

    public String name() {
        return playerName == null ? "" : playerName;
    }

    public String reasonText() {
        return reason == null ? "" : reason;
    }
}
