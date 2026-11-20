package com.guildban.command;

import com.guildban.GuildBanPlugin;
import com.guildban.config.Messages;
import com.guildban.config.Settings;
import com.guildban.config.Subscription;
import com.guildban.core.BanListCache;
import com.guildban.util.ShareKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * {@code /gban} 主命令。
 *
 * <p>所有需要联网的子命令（check / whitelist）都会先在本地解析 UUID，
 * 再切回全局区域线程发消息 —— 这样既不会卡主线程，也不会在错误线程操作玩家对象。</p>
 */
public final class GuildBanCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of(
            "help", "banlist", "check", "whitelist", "share", "subscribe", "exempt",
            "interval", "status", "reload");

    private final GuildBanPlugin plugin;

    public GuildBanCommand(GuildBanPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Settings settings = plugin.settings();
        Messages messages = settings.messages;

        if (!sender.hasPermission("guildban.admin")) {
            sender.sendMessage(messages.line("&c你没有权限使用这个命令。"));
            return true;
        }

        if (args.length == 0) {
            sendHelp(sender, messages);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "help" -> sendHelp(sender, messages);
            case "reload" -> {
                plugin.reloadEverything();
                say(sender, messages.format("Reloaded", "配置已重载。"));
            }
            case "status" -> sendStatus(sender, settings, messages);
            case "banlist" -> banlist(sender, args, messages);
            case "check" -> {
                if (args.length < 2) {
                    sendHelp(sender, messages);
                    return true;
                }
                check(sender, args[1]);
            }
            case "lookup" -> {
                // 已移除：check 的输出里本来就带 UUID
                say(sender, "&elookup 已移除，请改用 &b/gban check <玩家名>");
            }
            case "share" -> share(sender, args, settings, messages);
            case "subscribe" -> subscribe(sender, args, messages);
            case "exempt" -> exempt(sender, args, messages);
            case "whitelist" -> whitelist(sender, args, messages);
            case "interval" -> interval(sender, args, settings, messages);
            default -> sendHelp(sender, messages);
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 子命令
    // ------------------------------------------------------------------

    /** 帮助条目：只列用法。 */
    private static final String[] HELP_ENTRIES = {
            "check <玩家名>",
            "status",
            "share <域名[:端口]>",
            "subscribe <密钥>",
            "exempt <地址[:端口]>",
            "interval",
            "whitelist add|remove <玩家>",
            "banlist <页码>",
            "reload",
    };

    private void sendHelp(CommandSender sender, Messages messages) {
        sender.sendMessage(Component.empty());
        sender.sendMessage(messages.line("&8&m                                        "));
        sender.sendMessage(messages.line("&b&lGuildBan &8» &f命令"));
        for (String entry : HELP_ENTRIES) {
            sender.sendMessage(messages.line("&8• &b/gban &f" + entry));
        }
        sender.sendMessage(messages.line("&8&m                                        "));
    }

    /** 输出全部封禁记录，每页 5 条（玩家名 + 来源 + 理由）。 */
    private void banlist(CommandSender sender, String[] args, Messages messages) {
        final int pageSize = 5;
        List<BanListCache.BanEntryView> all = plugin.cache().allBans();
        if (all.isEmpty()) {
            say(sender, "&7暂无封禁记录。");
            return;
        }

        int pages = (all.size() + pageSize - 1) / pageSize;
        int page = 1;
        if (args.length >= 2) {
            try {
                page = Integer.parseInt(args[1]);
            } catch (NumberFormatException ignored) {
                page = 1;
            }
        }
        page = Math.max(1, Math.min(page, pages));

        sender.sendMessage(messages.line("&8&m                                        "));
        sender.sendMessage(messages.line("&b&lGuildBan &8» &f封禁记录 &8· &7第 &f" + page
                + "&7/&f" + pages + "&7 页 &8· &7共 &f" + all.size() + "&7 条"));

        int from = (page - 1) * pageSize;
        int to = Math.min(from + pageSize, all.size());
        for (int i = from; i < to; i++) {
            BanListCache.BanEntryView entry = all.get(i);
            String name = entry.name() == null || entry.name().isBlank()
                    ? "&8未知玩家"
                    : "&f" + sanitize(entry.name());
            String reason = entry.reason() == null || entry.reason().isBlank()
                    ? "&8（无理由）"
                    : "&7" + sanitize(entry.reason());
            String server = entry.local() ? "&d本服" : "&b" + entry.server();

            sender.sendMessage(messages.line("&8" + (i + 1) + ". &r" + name
                    + " &8· " + server + " &8· " + reason));
        }

        sender.sendMessage(messages.line("&8&m                                        "));
        if (pages > 1) {
            int next = page < pages ? page + 1 : 1;
            say(sender, "&7翻页：&b/gban banlist " + next + "&8（共 " + pages + " 页）");
        }
    }



    private void sendStatus(CommandSender sender, Settings settings, Messages messages) {
        sender.sendMessage(messages.line("&b本服封禁：" + plugin.cache().localBanCount() + " 人"));
        sender.sendMessage(messages.line("&b已同步他服封禁：" + plugin.cache().remoteBanCount() + " 人"));
        sender.sendMessage(messages.line("&b订阅服务器数：" + settings.subscriptions.size()));
        sender.sendMessage(messages.line("&b对外分享：" + (settings.broadcastEnabled ? "&a开启" : "&c关闭")));
        sender.sendMessage(messages.line("&bPing 分发："
                + (settings.broadcastEnabled && settings.viaPingEnabled ? "&a开启" : "&c关闭")));
        sender.sendMessage(messages.line("&b主动上传：" + (settings.activeModeEnabled ? "&a开启" : "&c关闭")));
        for (Subscription subscription : settings.subscriptions) {
            sender.sendMessage(messages.line("&7 - " + subscription.address()));
        }
    }

    private void check(CommandSender sender, String target) {
        Messages messages = plugin.settings().messages;
        sender.sendMessage(messages.line(messages.format("Processing", "查询中…")));

        resolveUuid(target, uuid -> {
            if (uuid == null) {
                say(sender, messages.format("PlayerNotExist", "找不到玩家 %s。", target));
                return;
            }
            int count = plugin.cache().count(uuid);
            if (count == 0) {
                say(sender, messages.format("PlayerState", "玩家 %s 状态：%s",
                        target + " (" + uuid + ")", "&a正常"));
                return;
            }
            say(sender, messages.format("PlayerState", "玩家 %s 状态：%s",
                    target + " (" + uuid + ")", "&c被 " + count + " 个服务器封禁"));
            for (BanListCache.RemoteBan ban : plugin.cache().sources(uuid)) {
                String reason = ban.reason().isBlank()
                        ? "&7（对方未填写理由）"
                        : "&f" + sanitize(ban.reason());
                // 理由已去掉 & / §，可以安全地整行交给 legacy 解析
                sender.sendMessage(messages.line("&7  - &b" + ban.server() + "&7  理由：" + reason));
            }
        });
    }

    /**
     * 把"玩家名 / UUID 字符串"解析成 UUID。
     *
     * <p>先试本地能确定的情况（避免每次查名字都请求 Mojang，也避免离线服查不到）；
     * 只有正版服 + 陌生名字才去联网查，查到后切回主线程再回调。</p>
     */
    private void resolveUuid(String target, java.util.function.Consumer<UUID> onMainThread) {
        UUID local = plugin.resolveLocalUuid(target);
        if (local != null) {
            onMainThread.accept(local);
            return;
        }
        plugin.getServer().getAsyncScheduler().runNow(plugin, task -> {
            UUID remote = plugin.lookupMojangUuid(target);
            plugin.getServer().getGlobalRegionScheduler()
                    .execute(plugin, () -> onMainThread.accept(remote));
        });
    }

    /** 理由来自别的服务器，去掉颜色代码，避免把对方写的 &c 带进来。 */
    private static String sanitize(String reason) {
        String cleaned = reason.replace('&', ' ').replace('§', ' ').trim();
        return cleaned.length() <= 80 ? cleaned : cleaned.substring(0, 80) + "…";
    }

    /**
     * {@code /gban share <本服域名[:端口]>}
     *
     * <p>写 {@code 域名} 时端口按 25565；写 {@code 域名:端口} 时严格用你写的端口
     * （对外端口和本服监听端口不一样时必须写，例如端口映射/中转）。</p>
     */
    private void share(CommandSender sender, String[] args, Settings settings, Messages messages) {
        if (args.length < 2) {
            sendHelp(sender, messages);
            return;
        }

        String arg = args[1].trim();
        String host = arg;
        int port = 25565;

        int colon = arg.lastIndexOf(':');
        if (colon > 0) {
            String portText = arg.substring(colon + 1);
            if (portText.matches("\\d{1,5}")) {
                int parsed = Integer.parseInt(portText);
                if (parsed >= 1 && parsed <= 65535) {
                    host = arg.substring(0, colon);
                    port = parsed;
                }
            }
        }

        if (host.contains(":")) {
            say(sender, "&e地址里出现了两个端口（&b" + arg + "&e）。只写一个，例如："
                    + "&b/gban share mc.example.com:1010");
            return;
        }

        if (!isPlausibleHost(host)) {
            say(sender, "&e请填本服的完整域名，例如 &b/gban share mc.example.com&e；"
                    + "对外端口不是 25565 时写成 &b/gban share mc.example.com:1010");
            return;
        }

        String key = ShareKey.encode(host, port);
        say(sender, messages.raw("YourSubscriptionKey",
                "把下面这串订阅密钥发给友服管理员，对方执行 /gban subscribe <密钥> 即可订阅本服："));

        // 密钥单独成行，可点击直接复制
        Component copyHint = Component.text("[点击复制] ", NamedTextColor.GRAY)
                .clickEvent(ClickEvent.copyToClipboard(key))
                .hoverEvent(HoverEvent.showText(Component.text("点击把密钥复制到剪贴板")));
        Component keyText = Component.text(key, NamedTextColor.YELLOW)
                .clickEvent(ClickEvent.copyToClipboard(key))
                .hoverEvent(HoverEvent.showText(Component.text("点击复制")));
        sender.sendMessage(Component.text("  ").append(copyHint).append(keyText));

        say(sender, "&7密钥指向：&b" + host + ":" + port + "&7；对方 &b/gban subscribe&7 粘进去即可。");

        if (!settings.broadcastEnabled || !settings.viaPingEnabled) {
            say(sender, "&c注意：本服没有开启 Ping 分发，对方订阅会失败。");
        }
    }

    /**
     * {@code /gban subscribe <密钥>}
     *
     * <p>密钥是 {@code /gban share} 输出的那段 Base64（内含对方域名和端口）。
     * 带空格、换行、整行粘贴（{@code GuildBan > xxx}）都能识别。</p>
     */
    private void subscribe(CommandSender sender, String[] args, Messages messages) {
        if (args.length < 2) {
            sendHelp(sender, messages);
            return;
        }
        String raw = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));

        // 还原成一段纯 Base64 后解析出 host:port
        String key = normalizeKey(raw);
        if (key.isEmpty()) {
            say(sender, "&e用法：&b/gban subscribe <密钥>&e，密钥在对方服执行 &b/gban share 域名&e 获取。");
            return;
        }

        String[] decoded = ShareKey.decode(key);
        if (decoded == null) {
            say(sender, messages.raw("InvalidSubscriptionKey", "&e无效的订阅密钥。"));
            say(sender, "&7请确认完整复制了对方 &b/gban share&7 输出的那段密钥，或让对方重新生成。");
            return;
        }
        String host = decoded[0];
        int port = Integer.parseInt(decoded[1]);

        if (host.isBlank() || host.contains(":") || host.contains(" ")) {
            say(sender, "&e密钥里的服务器地址看起来不合法（&b" + host
                    + "&e），请让对方重新 &b/gban share&e 生成。");
            return;
        }

        for (Subscription existing : plugin.settings().subscriptions) {
            if (existing.host().equalsIgnoreCase(host) && existing.port() == port) {
                say(sender, "&e该服务器已经在订阅列表里了（" + host + ":" + port + "），没有重复添加。"
                        + "如需重订，先 /gban exempt " + host + ":" + port + " 再重新订阅。");
                return;
            }
        }

        plugin.addSubscription(new Subscription(host, port));
        say(sender, messages.format("SubscriptionKeyAdded", "已添加订阅：%s", host + ":" + port));
    }

    private void exempt(CommandSender sender, String[] args, Messages messages) {
        if (args.length < 2) {
            sendHelp(sender, messages);
            return;
        }
        if (plugin.removeSubscription(args[1])) {
            say(sender, messages.format("SubscriptionExempted", "已取消订阅：%s", args[1]));
        } else {
            say(sender, messages.format("FailedExempting", "取消订阅失败：%s（不存在该订阅？）", args[1]));
        }
    }

    /**
     * 从"可能带前后缀/空格/换行/旧前缀"的文本里，还原出一段纯 Base64 密钥。
     *
     * <p>做法：按空白切开，逐段去掉旧前缀和非 Base64 字符，取最长且像密钥的那一段。
     * 这样 {@code GuildBan > xxxx}、{@code "xxxx"}、带换行的整段粘贴都能正确取到密钥，
     * 而 "GuildBan" 这类短单词不会混进来。</p>
     */
    private static String normalizeKey(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\u00A0', ' ').trim();
        String best = "";
        for (String token : text.split("[\\s\"'`]+")) {
            String candidate = token.replaceAll("(?i)^GB[12]\\.", "");
            candidate = candidate.replaceAll("[^A-Za-z0-9+/=]", "");
            if (candidate.length() >= 12 && candidate.length() > best.length()) {
                best = candidate;
            }
        }
        return best;
    }

    /** 粗略校验：能当域名/IP 用的地址才允许生成密钥（只写域名，不要带端口）。 */
    private static boolean isPlausibleHost(String host) {
        return host != null && !host.isBlank() && !host.contains(" ") && !host.contains(":")
                && (host.equalsIgnoreCase("localhost") || host.contains(".") || host.matches("\\d+"));
    }

    /**
     * {@code /gban interval} —— 不带参数：显示当前间隔并立刻拉取一次；
     * 带参数：把间隔改成 1m ~ 24h 之间的任意值。
     */
    private void interval(CommandSender sender, String[] args, Settings settings, Messages messages) {
        if (args.length < 2) {
            say(sender, "&b当前拉取间隔：" + formatPeriod(settings.subscriptionPeriodMinutes)
                    + "&7（支持 1m~24h，常用 10m / 20m / 30m / 60m）");
            if (settings.subscriptions.isEmpty()) {
                say(sender, "&7本服还没有订阅任何服务器。");
                return;
            }
            say(sender, "&7正在手动拉取一次…");
            plugin.pullNow((success, total) -> say(sender, success == total
                    ? "&a已拉取完成：" + success + " 台服务器全部成功。"
                    : "&e已拉取完成：" + success + "/" + total + " 台成功，失败的详见控制台。"));
            return;
        }
        Long minutes = parsePeriod(args[1]);
        if (minutes == null) {
            say(sender, messages.format("Error", "错误：%s",
                    "时间格式不对，支持 1m~24h（例如 10m / 20m / 30m / 60m / 12h / 24h）"));
            return;
        }
        plugin.setSubscriptionPeriod(minutes);
        say(sender, "&a拉取间隔已改为 " + formatPeriod(minutes) + "&7（已立即生效）");
    }

    /** 把 {@code 30m / 1h / 12h / 24h / 45} 解析成分钟数；格式不对返回 {@code null}。 */
    private static Long parsePeriod(String raw) {
        String text = raw.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return null;
        }
        double value;
        double multiplier;
        try {
            if (text.endsWith("m")) {
                value = Double.parseDouble(text.substring(0, text.length() - 1));
                multiplier = 1;
            } else if (text.endsWith("h")) {
                value = Double.parseDouble(text.substring(0, text.length() - 1));
                multiplier = 60;
            } else if (text.endsWith("d")) {
                value = Double.parseDouble(text.substring(0, text.length() - 1));
                multiplier = 1440;
            } else {
                value = Double.parseDouble(text);
                multiplier = 1;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        long minutes = Math.round(value * multiplier);
        if (minutes < 1 || minutes > 1440) {
            return null;
        }
        return minutes;
    }

    private static String formatPeriod(double minutes) {
        long whole = Math.round(minutes);
        if (whole % 60 == 0) {
            return (whole / 60) + "h";
        }
        return whole + "m";
    }

    private void whitelist(CommandSender sender, String[] args, Messages messages) {
        if (args.length < 3 || (!args[1].equalsIgnoreCase("add") && !args[1].equalsIgnoreCase("remove"))) {
            sendHelp(sender, messages);
            return;
        }
        boolean adding = args[1].equalsIgnoreCase("add");
        String target = args[2];

        resolveUuid(target, uuid -> {
            if (uuid == null) {
                say(sender, messages.format("PlayerNotExist", "找不到玩家 %s。", target));
                return;
            }
            if (adding) {
                plugin.addWhitelist(uuid);
                say(sender, messages.format("WhitelistAdded", "已将 %s 加入白名单", target + " (" + uuid + ")"));
            } else {
                plugin.removeWhitelist(uuid);
                say(sender, messages.format("WhitelistRemoved", "已将 %s 移出白名单", target + " (" + uuid + ")"));
            }
        });
    }

    // ------------------------------------------------------------------
    // Tab 补全
    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("guildban.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            return filter(SUBCOMMANDS, args[0]);
        }
        if (args.length == 2) {
            if (args[0].equalsIgnoreCase("whitelist")) {
                return filter(List.of("add", "remove"), args[1]);
            }
            if (args[0].equalsIgnoreCase("exempt")) {
                List<String> addresses = new ArrayList<>();
                for (Subscription subscription : plugin.settings().subscriptions) {
                    addresses.add(subscription.address());
                }
                return filter(addresses, args[1]);
            }
            if (args[0].equalsIgnoreCase("interval")) {
                return filter(List.of("10m", "20m", "30m", "60m"), args[1]);
            }
            if (args[0].equalsIgnoreCase("banlist")) {
                int pages = Math.max(1, (plugin.cache().allBans().size() + 12) / 13);
                List<String> pageNumbers = new ArrayList<>();
                for (int i = 1; i <= Math.min(pages, 10); i++) {
                    pageNumbers.add(String.valueOf(i));
                }
                return filter(pageNumbers, args[1]);
            }
        }
        return List.of();
    }

    private static List<String> filter(List<String> candidates, String prefix) {
        List<String> result = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
                result.add(candidate);
            }
        }
        return result;
    }

    private void say(CommandSender sender, String legacy) {
        sender.sendMessage(plugin.settings().messages.line(legacy));
    }
}
