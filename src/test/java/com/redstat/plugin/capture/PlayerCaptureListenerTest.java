package com.redstat.plugin.capture;

import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerCaptureListenerTest {

    private final EventQueue queue = new EventQueue(8);
    private final SessionRegistry sessions = new SessionRegistry();
    private final HandshakeHosts hosts = new HandshakeHosts();
    private final List<LogRecord> warnings = new ArrayList<>();
    private final PlayerCaptureListener listener =
            new PlayerCaptureListener(queue, warnings(), sessions, hosts);

    private WarningLogger warnings() {
        Logger logger = Logger.getLogger("capture-test-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return new WarningLogger(logger, 0); // no rate limit for deterministic assertions
    }

    @Test
    void joinEventHasNormalizedDomainFreshIdsAndSession() {
        UUID player = UUID.randomUUID();
        RedstatEvent join = listener.buildJoinEvent(player, "Vote-Site.Example.COM:25565.");

        assertEquals("join", join.type());
        assertEquals(player.toString(), join.playerUuid());
        assertEquals("vote-site.example.com", join.domain());
        assertTrue(join.metadata().isEmpty());
        assertDoesNotThrow(() -> UUID.fromString(join.eventId()));
        assertDoesNotThrow(() -> UUID.fromString(join.sessionId()));
        assertDoesNotThrow(() -> Instant.parse(join.occurredAt()));
        assertEquals(join.sessionId(), sessions.finish(player));
    }

    @Test
    void quitEventPairsWithJoinAndHasNullDomain() {
        UUID player = UUID.randomUUID();
        RedstatEvent join = listener.buildJoinEvent(player, "example.com");
        RedstatEvent quit = listener.buildQuitEvent(player);

        assertEquals("quit", quit.type());
        assertEquals(player.toString(), quit.playerUuid());
        assertNull(quit.domain());
        assertEquals(join.sessionId(), quit.sessionId());
        assertNull(sessions.finish(player));
        assertTrue(warnings.isEmpty());
    }

    @Test
    void unknownQuitIsStillWellFormedAndWarns() {
        RedstatEvent quit = listener.buildQuitEvent(UUID.randomUUID());
        assertEquals("quit", quit.type());
        assertNotNull(UUID.fromString(quit.sessionId()));
        assertNull(quit.domain());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).getMessage().contains("without a recorded join session"));
    }

    @Test
    void enqueueWarnsOnFullQueue() {
        EventQueue full = new EventQueue(1);
        RedstatEvent first = listener.buildJoinEvent(UUID.randomUUID(), "example.com");
        RedstatEvent second = listener.buildJoinEvent(UUID.randomUUID(), "example.com");
        assertTrue(full.offer(first));

        new PlayerCaptureListener(full, warnings(), sessions, hosts).enqueue(second);
        assertEquals(1, full.droppedCount());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).getMessage().contains("queue full"));
    }

    @Test
    void realBukkitEventHandlersEnqueueJoinAndQuit() {
        UUID uuid = UUID.randomUUID();
        Player player = fakePlayer(uuid);
        hosts.store(uuid, "Vote-Site.Example.COM:25565.");

        listener.onJoin(new PlayerJoinEvent(player, (String) null));
        listener.onQuit(new PlayerQuitEvent(player, (String) null));

        List<RedstatEvent> drained = queue.drain(10);
        assertEquals(2, drained.size());
        assertEquals("join", drained.get(0).type());
        assertEquals("quit", drained.get(1).type());
        assertEquals("vote-site.example.com", drained.get(0).domain());
        assertNull(drained.get(1).domain());
        assertEquals(drained.get(0).sessionId(), drained.get(1).sessionId());
        assertEquals(0, hosts.size());
        assertTrue(warnings.isEmpty());
    }

    private static Player fakePlayer(UUID uuid) {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> uuid;
                    case "toString" -> "FakePlayer";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }
}
