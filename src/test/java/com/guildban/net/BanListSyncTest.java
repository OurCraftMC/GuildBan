package com.guildban.net;

import com.guildban.ban.BannedPlayer;
import com.guildban.config.Subscription;
import com.guildban.core.BanListCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BanListSyncTest {
    @TempDir Path directory;
    private final Subscription a = new Subscription("a.example", 25565);
    private final Subscription b = new Subscription("b.example", 25565);
    private final UUID id = UUID.randomUUID();
    private final Map<UUID, BannedPlayer> bans = Map.of(id, new BannedPlayer(id, "Alex", "reason"));

    @Test
    void unsubscribeDropsOnlyThatSourceAndRejectsItsLateResponse() {
        Path file = directory.resolve("banlist.json");
        var cache = new BanListCache(file);
        cache.setSubscriptions(List.of(a, b));
        assertTrue(cache.replaceRemoteBans(a, bans));
        assertTrue(cache.replaceRemoteBans(b, bans));
        assertEquals(2, cache.count(id));

        assertTrue(cache.setSubscriptions(List.of(b)));
        assertFalse(cache.replaceRemoteBans(a, bans));
        assertEquals(List.of(b.address()), cache.sources(id).stream().map(BanListCache.RemoteBan::server).toList());
        cache.save();

        var restarted = new BanListCache(file);
        restarted.load();
        assertEquals(1, restarted.count(id));
        assertEquals(b.address(), restarted.sources(id).getFirst().server());

        var resubscribed = new Subscription(a.host(), a.port());
        cache.setSubscriptions(List.of(resubscribed, b));
        assertFalse(cache.replaceRemoteBans(a, bans));
        assertTrue(cache.replaceRemoteBans(resubscribed, bans));
    }

    @Test
    void startupPrunesOrphansFromLegacyCache() throws IOException {
        Path file = directory.resolve("banlist.json");
        Files.writeString(file, """
                [{"uuid":"%s","server":["a.example:25565","B.EXAMPLE:25565"]}]
                """.formatted(id));
        var cache = new BanListCache(file);
        cache.load();
        assertTrue(cache.setSubscriptions(List.of(b)));
        assertEquals(1, cache.count(id));
        assertEquals(b.address(), cache.sources(id).getFirst().server());
        assertTrue(cache.setSubscriptions(List.of()));
        assertEquals(0, cache.remoteBanCount());
        cache.save();
        assertEquals("[]", Files.readString(file).trim());
    }

    @Test
    void firstConfirmedEmptyScanClearsOnlyThePublishersOldBans() {
        var publisher = new BanListCache(directory.resolve("publisher.json"));
        var subscriber = new BanListCache(directory.resolve("subscriber.json"));
        subscriber.setSubscriptions(List.of(a, b));
        subscriber.replaceRemoteBans(a, bans);
        subscriber.replaceRemoteBans(b, bans);

        assertNull(SubscriptionPoller.parsePayload(publisher.payload()));
        assertTrue(publisher.setLocalBans(Map.of()));
        assertEquals("[]", publisher.payload());
        assertTrue(subscriber.replaceRemoteBans(a, SubscriptionPoller.parsePayload(publisher.payload())));
        assertEquals(1, subscriber.count(id));
        assertEquals(b.address(), subscriber.sources(id).getFirst().server());
        assertFalse(publisher.setLocalBans(Map.of()));

        assertTrue(publisher.setLocalBans(bans));
        assertEquals(bans, SubscriptionPoller.parsePayload(publisher.payload()));
        assertTrue(publisher.setLocalBans(Map.of()));
        assertEquals("[]", publisher.payload());
    }
}
