package com.guildban.util;

import com.guildban.config.Settings;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class AccessControlTest {
    @Test
    void shippedConfigOnlyAllowsLoopback() throws IOException {
        try (var reader = new InputStreamReader(
                Objects.requireNonNull(getClass().getResourceAsStream("/config.yml")), StandardCharsets.UTF_8)) {
            var access = Settings.load(YamlConfiguration.loadConfiguration(reader)).accessControl;
            assertFalse(access.canAccess(InetAddress.ofLiteral("192.0.2.7")));
            assertFalse(access.canAccess(null));
            assertTrue(access.canAccess(InetAddress.ofLiteral("127.0.0.1")));
            assertTrue(access.canAccess(InetAddress.ofLiteral("::1")));
        }
    }

    @Test
    void explicitPeerIsAllowedAndRateLimited() {
        InetAddress peer = InetAddress.ofLiteral("2001:db8::12");
        var access = new AccessControl(true, true, List.of("2001:db8::12"), false, List.of(), 1);
        assertFalse(access.canAccess(InetAddress.ofLiteral("2001:db8::13")));
        assertTrue(access.canAccess(peer));
        assertFalse(access.canAccess(peer));
    }

    @Test
    void disabledAccessControlAndBlacklistOnlyModeStillWork() {
        InetAddress peer = InetAddress.ofLiteral("192.0.2.7");
        assertTrue(AccessControl.permissive().canAccess(peer));
        var access = new AccessControl(true, false, List.of(), true, List.of("192.0.2.7"), 0);
        assertFalse(access.canAccess(peer));
        assertTrue(access.canAccess(InetAddress.ofLiteral("192.0.2.8")));
    }
}
