package com.guildban.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.guildban.ban.BannedPlayer;
import com.guildban.config.Subscription;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存中的封禁名单 + {@code banlist.json} 缓存。
 *
 * <p>存两份数据：</p>
 * <ul>
 *   <li><b>本服名单</b>：{@code UUID -> (玩家名, 理由)}，序列化后对外发布；</li>
 *   <li><b>他服名单</b>：{@code UUID -> (来源服务器 -> (玩家名, 理由))}，
 *       登录时按"命中几台服务器"和阈值比较，供 {@code /gban check}、{@code /gban banlist} 展示。</li>
 * </ul>
 *
 * <p>线程模型：网络线程（订阅拉取）和主线程（登录事件）会同时访问，
 * 因此对外方法全部是并发安全的。</p>
 */
public final class BanListCache {

    /** 一条"被某服封禁"的记录。 */
    public record RemoteBan(String server, String name, String reason) {
    }

    /**
     * 供 {@code /gban banlist} 展示的一条记录：玩家、来源、理由。
     *
     * @param local 是否为本服自己的封禁（来源会显示成"本服"）
     */
    public record BanEntryView(UUID uuid, String name, String server, String reason, boolean local) {
    }

    /** 理由最多保留多少个字符，避免 MOTD 载荷被超长理由撑爆。 */
    private static final int MAX_REASON_LENGTH = 160;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 玩家 UUID -> (来源服务器地址 -> 封禁记录)。 */
    private final Map<UUID, Map<String, RemoteBan>> remoteBans = new ConcurrentHashMap<>();
    private final Map<String, Subscription> subscriptions = new HashMap<>();

    /** 本服封禁的玩家 -> 封禁记录（用于对外广播）。 */
    private final Map<UUID, BannedPlayer> localBans = new ConcurrentHashMap<>();

    /** 本服名单序列化后的单行文本，MOTD 分发与主动上传都用它。 */
    private volatile String payload = "";

    private final Path file;

    public BanListCache(Path file) {
        this.file = file;
    }

    // ------------------------------------------------------------------
    // 远端名单（别服分享给我们的）
    // ------------------------------------------------------------------

    /** 更新有效订阅，并清理从旧版缓存或之前配置中遗留的来源。 */
    public synchronized boolean setSubscriptions(List<Subscription> active) {
        subscriptions.clear();
        for (Subscription subscription : active) {
            subscriptions.put(subscription.address(), subscription);
        }
        boolean removed = false;
        for (var entry : remoteBans.entrySet()) {
            var sources = entry.getValue();
            if (sources.keySet().retainAll(subscriptions.keySet())) {
                removed = true;
                if (sources.isEmpty()) {
                    remoteBans.remove(entry.getKey());
                }
            }
        }
        return removed;
    }

    private void addRemoteBan(UUID uuid, String server, String name, String reason) {
        server = server.toLowerCase(Locale.ROOT);
        remoteBans.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>())
                .put(server, new RemoteBan(server, trimName(name), trim(reason)));
    }

    /**
     * 用一份最新名单整体替换某台服务器的记录，并清掉对方已解封的玩家。
     *
     * @param latest 对方当前的 {@code UUID -> 封禁记录}
     */
    public synchronized boolean replaceRemoteBans(Subscription subscription, Map<UUID, BannedPlayer> latest) {
        String server = subscription.address();
        // 每次加载配置都会创建新的订阅实例。退订后又订回同一地址，也应丢弃旧请求的响应。
        if (subscriptions.get(server) != subscription) {
            return false;
        }
        for (Map.Entry<UUID, Map<String, RemoteBan>> entry : remoteBans.entrySet()) {
            Map<String, RemoteBan> sources = entry.getValue();
            if (sources.containsKey(server) && !latest.containsKey(entry.getKey())) {
                sources.remove(server);
                if (sources.isEmpty()) {
                    remoteBans.remove(entry.getKey(), sources);
                }
            }
        }
        latest.forEach((uuid, ban) -> addRemoteBan(uuid, server, ban.name(), ban.reasonText()));
        return true;
    }

    /** 某玩家被多少台服务器封禁。 */
    public int count(UUID uuid) {
        Map<String, RemoteBan> sources = remoteBans.get(uuid);
        return sources == null ? 0 : sources.size();
    }

    /** 封禁该玩家的服务器与理由，按服务器地址排序。 */
    public List<RemoteBan> sources(UUID uuid) {
        Map<String, RemoteBan> sources = remoteBans.get(uuid);
        if (sources == null) {
            return List.of();
        }
        List<RemoteBan> result = new ArrayList<>(sources.size());
        result.addAll(sources.values());
        result.sort((a, b) -> a.server().compareTo(b.server()));
        return result;
    }

    public int remoteBanCount() {
        return remoteBans.size();
    }

    /**
     * 所有 GuildBan 知道的封禁记录（他服同步来的 + 本服自己的），用于 {@code /gban banlist}。
     *
     * <p>按"来源 + 玩家名/UUID"排序，保证每次翻页顺序一致。</p>
     */
    public List<BanEntryView> allBans() {
        List<BanEntryView> result = new ArrayList<>();
        remoteBans.forEach((uuid, sources) -> sources.values().forEach(ban ->
                result.add(new BanEntryView(uuid, ban.name(), ban.server(), ban.reason(), false))));
        localBans.forEach((uuid, ban) ->
                result.add(new BanEntryView(uuid, ban.name(), "本服", ban.reasonText(), true)));
        result.sort((a, b) -> {
            int byServer = a.server().compareTo(b.server());
            if (byServer != 0) {
                return byServer;
            }
            int byName = a.name().compareToIgnoreCase(b.name());
            return byName != 0 ? byName : a.uuid().toString().compareTo(b.uuid().toString());
        });
        return result;
    }

    // ------------------------------------------------------------------
    // 本服名单（对外广播）
    // ------------------------------------------------------------------

    /**
     * 更新本服封禁集合并重新生成载荷。
     *
     * @return 名单是否发生变化
     */
    public boolean setLocalBans(Map<UUID, BannedPlayer> bans) {
        Map<UUID, BannedPlayer> latest = new LinkedHashMap<>();
        bans.forEach((uuid, ban) -> latest.put(uuid,
                new BannedPlayer(uuid, trimName(ban.name()), trim(ban.reasonText()))));
        if (!payload.isEmpty() && latest.equals(localBans)) {
            return false;
        }
        localBans.clear();
        localBans.putAll(latest);
        buildPayload(localBans);
        return true;
    }

    public int localBanCount() {
        return localBans.size();
    }

    /** 供 MOTD 读取的名单载荷（单行 JSON）。 */
    public String payload() {
        return payload;
    }

    /**
     * 把本服名单序列化成 JSON 数组。
     *
     * <p>结构：</p>
     * <pre>[{"uuid":"069a...","name":"Steve","reason":"作弊"}]</pre>
     */
    private void buildPayload(Map<UUID, BannedPlayer> bans) {
        JsonArray array = new JsonArray();
        for (Map.Entry<UUID, BannedPlayer> entry : bans.entrySet()) {
            JsonObject object = new JsonObject();
            object.addProperty("uuid", entry.getKey().toString());
            object.addProperty("name", entry.getValue().name());
            object.addProperty("reason", entry.getValue().reasonText());
            array.add(object);
        }
        this.payload = array.toString();
    }

    // ------------------------------------------------------------------
    // 磁盘缓存
    // ------------------------------------------------------------------

    /** 读取 banlist.json；文件不存在或损坏时静默跳过，同时兼容旧格式。 */
    public void load() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            JsonElement root = com.google.gson.JsonParser.parseString(json);
            if (!root.isJsonArray()) {
                return;
            }
            for (JsonElement element : root.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject object = element.getAsJsonObject();
                try {
                    UUID uuid = UUID.fromString(object.get("uuid").getAsString());
                    if (object.has("bans")) {
                        for (JsonElement ban : object.getAsJsonArray("bans")) {
                            JsonObject banObject = ban.getAsJsonObject();
                            addRemoteBan(uuid,
                                    banObject.get("server").getAsString(),
                                    banObject.has("name") ? banObject.get("name").getAsString() : "",
                                    banObject.has("reason") ? banObject.get("reason").getAsString() : "");
                        }
                    } else if (object.has("server")) {
                        // 旧版缓存：只有服务器地址，没有理由/名字
                        for (JsonElement server : object.getAsJsonArray("server")) {
                            addRemoteBan(uuid, server.getAsString(), "", "");
                        }
                    }
                } catch (RuntimeException ignored) {
                    // 单条坏数据不影响整体加载
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // 缓存损坏就当空的
        }
    }

    /** 原子写盘，避免服务器在写一半时被杀导致 JSON 损坏。 */
    public synchronized void save() {
        JsonArray array = new JsonArray();
        for (Map.Entry<UUID, Map<String, RemoteBan>> entry : remoteBans.entrySet()) {
            JsonObject object = new JsonObject();
            object.addProperty("uuid", entry.getKey().toString());

            JsonArray bans = new JsonArray();
            for (RemoteBan ban : entry.getValue().values()) {
                JsonObject banObject = new JsonObject();
                banObject.addProperty("server", ban.server());
                banObject.addProperty("name", ban.name());
                banObject.addProperty("reason", ban.reason());
                bans.add(banObject);
            }
            object.add("bans", bans);
            array.add(object);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(array), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 玩家名最多保留 16 个字符（MC 用户名上限）。 */
    private static String trimName(String name) {
        if (name == null) {
            return "";
        }
        String cleaned = name.replace('\n', ' ').replace('\r', ' ').trim();
        return cleaned.length() <= 16 ? cleaned : cleaned.substring(0, 16);
    }

    private static String trim(String reason) {
        if (reason == null) {
            return "";
        }
        String cleaned = reason.replace('\n', ' ').replace('\r', ' ').trim();
        return cleaned.length() <= MAX_REASON_LENGTH ? cleaned : cleaned.substring(0, MAX_REASON_LENGTH);
    }
}
