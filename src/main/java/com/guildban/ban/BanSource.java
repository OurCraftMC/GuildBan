package com.guildban.ban;

import java.util.Map;
import java.util.UUID;

/**
 * 一个"封禁名单来源"：本服原版封禁表、LiteBans、AdvancedBan 等。
 *
 * <p>返回 {@code UUID -> 封禁记录}，记录里带玩家名和理由，
 * 这样订阅方用 {@code /gban banlist} 就能直接显示出"谁、为什么、被哪台服封"。</p>
 */
public interface BanSource {

    /** 在日志 / 状态信息里显示的名字。 */
    String name();

    /**
     * 收集当前仍然有效的封禁。
     *
     * @return 玩家 UUID 到封禁记录
     * @throws Exception 来源不可用（例如对方插件没装好），由调用方记录并跳过
     */
    Map<UUID, BannedPlayer> collect() throws Exception;
}
