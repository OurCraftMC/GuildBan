package com.guildban.config;

import com.guildban.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;

/**
 * 全部可翻译文本。键名与旧版 {@code Message.*} 完全一致，
 * 老配置文件可以直接沿用。
 */
public final class Messages {

    private static final List<String> DEFAULT_HELP = List.of(
            "/gban check <玩家名或UUID>  查看某玩家被哪些服封禁、理由是什么",
            "/gban whitelist add|remove <玩家名或UUID>  白名单管理",
            "/gban share <你的域名>  生成订阅密钥",
            "/gban subscribe <密钥>  订阅其他服务器（密钥由对方 /gban share 生成）",
            "/gban exempt <服务器地址>  临时取消订阅",
            "/gban interval [10m|20m|30m|60m]  查看/设置拉取间隔（不带参数=立即拉一次）",
            "/gban status  查看运行状态",
            "/gban reload  重载配置");

    private final FileConfiguration cfg;

    public Messages(FileConfiguration cfg) {
        this.cfg = cfg;
    }

    /** 读取原始文本（保留 & 颜色码）。 */
    public String raw(String key, String def) {
        return cfg.getString("Message." + key, def);
    }

    /** 读取并做 {@code %s} 填充。 */
    public String format(String key, String def, Object... args) {
        String template = raw(key, def);
        return String.format(template, args);
    }

    public Component prefix() {
        return Text.legacy(raw("MessagePrefix", "&bGuildBan &3> &r"));
    }

    /** 给一行文本加上统一前缀。 */
    public Component line(String legacyText) {
        return prefix().append(Text.legacy(legacyText));
    }

    public List<String> helpLines() {
        List<String> configured = cfg.getStringList("Message.HelpMessageList");
        return configured == null || configured.isEmpty() ? DEFAULT_HELP : new ArrayList<>(configured);
    }
}
