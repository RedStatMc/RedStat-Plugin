package com.redstat.plugin.capture;

import com.google.gson.JsonParser;
import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.testutil.PluginFakes;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerCaptureListenerTest {

    @TempDir
    Path tempDir;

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

    private ConfigManager config(boolean captureIp) {
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigManager manager = new ConfigManager(PluginFakes.plugin(yaml, tempDir, null));
        manager.load(); // fills in capture.ip=true by default
        if (!captureIp) {
            manager.set("capture.ip", false);
        }
        return manager;
    }

    @Test
    void joinEventHasNormalizedDomainFreshIdsAndSession() {
        UUID player = UUID.randomUUID();
        RedstatEvent join = listener.buildJoinEvent(player, "Vote-Site.Example.COM:25565.");

        assertEquals("join", join.type());
        assertEquals(player.toString(), join.playerUuid());
        assertEquals("vote-site.example.com", join.domain());
        assertNull(join.ip());
        assertTrue(join.metadata().isEmpty());
        assertDoesNotThrow(() -> UUID.fromString(join.eventId()));
        assertDoesNotThrow(() -> UUID.fromString(join.sessionId()));
        assertDoesNotThrow(() -> Instant.parse(join.occurredAt()));
        assertEquals(join.sessionId(), sessions.finish(player));
    }

    @Test
    void quitEventPairsWithJoinAndHasNullDomainAndIp() {
        UUID player = UUID.randomUUID();
        RedstatEvent join = listener.buildJoinEvent(player, "example.com", "203.0.113.42");
        RedstatEvent quit = listener.buildQuitEvent(player);

        assertEquals("203.0.113.42", join.ip());
        assertEquals("quit", quit.type());
        assertEquals(player.toString(), quit.playerUuid());
        assertNull(quit.domain());
        assertNull(quit.ip());
        assertFalse(JsonParser.parseString(quit.toJson()).getAsJsonObject().has("ip"));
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
        assertNull(quit.ip());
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
        Player player = fakePlayer(uuid, null, "NovaKnight");
        hosts.store(uuid, "Vote-Site.Example.COM:25565.");

        listener.onJoin(new PlayerJoinEvent(player, (String) null));
        listener.onQuit(new PlayerQuitEvent(player, (String) null));

        List<RedstatEvent> drained = queue.drain(10);
        assertEquals(2, drained.size());
        assertEquals("join", drained.get(0).type());
        assertEquals("quit", drained.get(1).type());
        assertEquals("vote-site.example.com", drained.get(0).domain());
        assertEquals("NovaKnight", drained.get(0).playerName());
        assertNull(drained.get(0).ip()); // fake player has no socket address
        assertNull(drained.get(1).domain());
        assertNull(drained.get(1).ip());
        assertNull(drained.get(1).playerName());
        assertEquals(drained.get(0).sessionId(), drained.get(1).sessionId());
        assertEquals(0, hosts.size());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void joinCapturesIpFromPlayerSocketWhenEnabled() {
        String ip = "203.0.113.42";
        UUID uuid = UUID.randomUUID();
        Player player = fakePlayer(uuid, new InetSocketAddress(ip, 25565));
        PlayerCaptureListener configured =
                new PlayerCaptureListener(queue, warnings(), sessions, hosts, config(true));

        configured.onJoin(new PlayerJoinEvent(player, (String) null));

        RedstatEvent join = queue.drain(1).get(0);
        assertEquals(ip, join.ip());
        assertEquals(ip, JsonParser.parseString(join.toJson()).getAsJsonObject().get("ip").getAsString());
        assertTrue(join.metadata().isEmpty());
        assertTrue(join.toJson().contains("\"ip\""));
        assertTrue(warnings.stream().noneMatch(record -> record.getMessage().contains(ip)));
    }

    @Test
    void disablingCaptureIpOmitsTheField() {
        UUID uuid = UUID.randomUUID();
        Player player = fakePlayer(uuid, new InetSocketAddress("203.0.113.42", 25565));
        PlayerCaptureListener configured =
                new PlayerCaptureListener(queue, warnings(), sessions, hosts, config(false));

        configured.onJoin(new PlayerJoinEvent(player, (String) null));

        RedstatEvent join = queue.drain(1).get(0);
        assertNull(join.ip());
        assertFalse(JsonParser.parseString(join.toJson()).getAsJsonObject().has("ip"));
    }

    @Test
    void unresolvedOrMissingAddressSendsNoIp() {
        UUID uuid = UUID.randomUUID();
        PlayerCaptureListener configured =
                new PlayerCaptureListener(queue, warnings(), sessions, hosts, config(true));

        configured.onJoin(new PlayerJoinEvent(
                fakePlayer(uuid, InetSocketAddress.createUnresolved("play.example.com", 25565)),
                (String) null));
        configured.onJoin(new PlayerJoinEvent(fakePlayer(UUID.randomUUID()), (String) null));

        List<RedstatEvent> joins = queue.drain(2);
        assertNull(joins.get(0).ip());
        assertNull(joins.get(1).ip());
        assertTrue(joins.stream().noneMatch(event -> event.toJson().contains("\"ip\"")));
    }

    @Test
    void quitNeverCarriesIpEvenWhenCaptureIsEnabled() {
        String ip = "2001:db8:0:0:0:0:0:5"; // InetAddress.getHostAddress() expands IPv6
        UUID uuid = UUID.randomUUID();
        Player player = fakePlayer(uuid, new InetSocketAddress(ip, 25565));
        PlayerCaptureListener configured =
                new PlayerCaptureListener(queue, warnings(), sessions, hosts, config(true));

        configured.onJoin(new PlayerJoinEvent(player, (String) null));
        configured.onQuit(new PlayerQuitEvent(player, (String) null));

        List<RedstatEvent> events = queue.drain(2);
        assertEquals(ip, events.get(0).ip());
        assertNull(events.get(1).ip());
        assertFalse(JsonParser.parseString(events.get(1).toJson()).getAsJsonObject().has("ip"));
        assertTrue(warnings.stream().noneMatch(record -> record.getMessage().contains(ip)));
    }

    @Test
    void ipIsNeverWrittenToAnyLogRecord() {
        String ip = "198.51.100.23";
        EventQueue full = new EventQueue(1);
        assertTrue(full.offer(listener.buildJoinEvent(UUID.randomUUID(), "example.com")));
        PlayerCaptureListener configured =
                new PlayerCaptureListener(full, warnings(), sessions, hosts, config(true));

        configured.onJoin(new PlayerJoinEvent(
                fakePlayer(UUID.randomUUID(), new InetSocketAddress(ip, 25565)), (String) null));

        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).getMessage().contains("queue full"));
        assertTrue(warnings.stream().noneMatch(record -> record.getMessage().contains(ip)));
    }

    private static Player fakePlayer(UUID uuid) {
        return fakePlayer(uuid, null, null);
    }

    private static Player fakePlayer(UUID uuid, InetSocketAddress address) {
        return fakePlayer(uuid, address, null);
    }

    private static Player fakePlayer(UUID uuid, InetSocketAddress address, String name) {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> uuid;
                    case "getAddress" -> address;
                    case "getName" -> name;
                    case "toString" -> "FakePlayer";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }
}
