package com.redstat.plugin.capture;

import com.destroystokyo.paper.event.player.PlayerHandshakeEvent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HandshakeHostsTest {

    public static final class FakeHandshakeEvent {
        public String getServerHostname() {
            return "Host.Example.COM:25565.";
        }
    }

    @Test
    void storeAndTakeAreOneShot() {
        HandshakeHosts hosts = new HandshakeHosts();
        UUID player = UUID.randomUUID();
        assertNull(hosts.take(player));
        hosts.store(player, "Vote-Site.Example.COM:25565.");
        assertEquals(1, hosts.size());
        assertEquals("Vote-Site.Example.COM:25565.", hosts.take(player));
        assertNull(hosts.take(player));
        assertEquals(0, hosts.size());
    }

    @Test
    void ipLiteralsAndNullsAreNotStored() {
        HandshakeHosts hosts = new HandshakeHosts();
        UUID player = UUID.randomUUID();
        hosts.store(player, "1.2.3.4");
        assertNull(hosts.take(player));
        hosts.store(player, "[2001:db8::1]:25565");
        assertNull(hosts.take(player));
        hosts.store(player, null);
        assertNull(hosts.take(player));
        hosts.store(null, "example.com");
        assertEquals(0, hosts.size());
    }

    @Test
    void reflectiveFallbackFindsKnownGetterOnly() {
        assertEquals("Host.Example.COM:25565.", HandshakeHosts.reflectiveHostname(new FakeHandshakeEvent()));
        assertNull(HandshakeHosts.reflectiveHostname(new Object()));
        assertNull(HandshakeHosts.reflectiveHostname(null));
    }

    @Test
    void handshakeListenerReadsVirtualHostWithoutReadingAddress() {
        HandshakeHosts hosts = new HandshakeHosts();
        UUID player = UUID.randomUUID();
        // Paper's event is constructible without a server; only the hostname is used.
        PlayerHandshakeEvent event = new PlayerHandshakeEvent("original", true);
        event.setUniqueId(player);
        event.setServerHostname("Vote-Site.Example.COM:25565.");

        new HandshakeCaptureListener(hosts).onHandshake(event);
        assertEquals("Vote-Site.Example.COM:25565.", hosts.take(player));
    }
}
