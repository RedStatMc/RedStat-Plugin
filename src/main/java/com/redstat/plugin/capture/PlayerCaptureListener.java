package com.redstat.plugin.capture;

import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.util.TimeUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Emits one {@code join} and one {@code quit} event per player session.
 *
 * <p>Handlers only validate, normalize and enqueue: no network, disk I/O,
 * sleeps or world mutation. When {@code capture.ip} is enabled, a join event
 * carries the player's socket IP for country attribution. The IP is never
 * logged and never placed in metadata; quit events always have a null IP. Join
 * events also carry the player's current in-game name so a UUID can be shown
 * with a human-readable label without an external lookup.
 */
public final class PlayerCaptureListener implements Listener {

    private static final String WARN_QUEUE_FULL = "capture-queue-full";
    private static final String WARN_UNKNOWN_SESSION = "capture-quit-without-session";

    private final EventQueue queue;
    private final WarningLogger warnings;
    private final SessionRegistry sessions;
    private final HandshakeHosts hosts;
    private final ConfigManager config;

    /** Convenience constructor used by the plugin: shared queue + warning logger. */
    public PlayerCaptureListener(EventQueue queue, WarningLogger warnings) {
        this(queue, warnings, new SessionRegistry(), HandshakeHosts.instance(), null);
    }

    /** Plugin wiring: shared services plus the loaded configuration. */
    public PlayerCaptureListener(EventQueue queue, WarningLogger warnings, ConfigManager config) {
        this(queue, warnings, new SessionRegistry(), HandshakeHosts.instance(), config);
    }

    /** Test seam without configuration; IP capture follows the default (enabled). */
    public PlayerCaptureListener(EventQueue queue, WarningLogger warnings,
                                 SessionRegistry sessions, HandshakeHosts hosts) {
        this(queue, warnings, sessions, hosts, null);
    }

    public PlayerCaptureListener(EventQueue queue, WarningLogger warnings,
                                 SessionRegistry sessions, HandshakeHosts hosts,
                                 ConfigManager config) {
        this.queue = Objects.requireNonNull(queue, "queue");
        this.warnings = Objects.requireNonNull(warnings, "warnings");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.hosts = Objects.requireNonNull(hosts, "hosts");
        this.config = config;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        String ip = captureIp() ? socketIp(player) : null;
        enqueue(buildJoinEvent(uuid, hosts.take(uuid), ip, socketName(player)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID player = event.getPlayer().getUniqueId();
        hosts.take(player); // discard a stale handshake entry, if any
        enqueue(buildQuitEvent(player));
    }

    /** Testable core of the join handler: host is normalized, session started. */
    RedstatEvent buildJoinEvent(UUID player, String host) {
        return buildJoinEvent(player, host, null, null);
    }

    /** Join event core with an optional, join-only IP from the player's socket. */
    RedstatEvent buildJoinEvent(UUID player, String host, String ip) {
        return buildJoinEvent(player, host, ip, null);
    }

    /** Join event core with an optional socket IP and current in-game name. */
    RedstatEvent buildJoinEvent(UUID player, String host, String ip, String playerName) {
        return new RedstatEvent("join", TimeUtil.newId(), player.toString(),
                sessions.start(player), TimeUtil.nowIso(), DomainUtil.normalize(host),
                ip, playerName);
    }

    /** Testable core of the quit handler: domain and IP null, session finished. */
    RedstatEvent buildQuitEvent(UUID player) {
        String sessionId = sessions.finish(player);
        if (sessionId == null) {
            // Plugin enabled mid-session: keep a well-formed event (session_id is required).
            sessionId = TimeUtil.newId();
            warnings.warn(WARN_UNKNOWN_SESSION,
                    "Player quit without a recorded join session; generated a fresh session id.");
        }
        return new RedstatEvent("quit", TimeUtil.newId(), player.toString(),
                sessionId, TimeUtil.nowIso(), null, Map.of(), null);
    }

    /** A listener created without a config still respects the {@code capture.ip=true} default. */
    private boolean captureIp() {
        return config == null || config.isCaptureIp();
    }

    /**
     * Reads only the player's socket address. Never logs the value, never writes
     * it to metadata; an unavailable address simply means no IP is sent.
     */
    private static String socketIp(Player player) {
        try {
            InetSocketAddress address = player.getAddress();
            if (address == null) {
                return null;
            }
            InetAddress inet = address.getAddress();
            return inet == null ? null : inet.getHostAddress();
        } catch (RuntimeException ignored) {
            // Unavailable address: silently send no IP. Never log it.
            return null;
        }
    }

    /**
     * Reads the current in-game name. A name is descriptive profile metadata,
     * not an identity key; the UUID remains the authoritative player id.
     */
    private static String socketName(Player player) {
        try {
            return player.getName();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** The single enqueue path, with a rate-limited warning on rejection. */
    void enqueue(RedstatEvent event) {
        if (!queue.offer(event)) {
            warnings.warn(WARN_QUEUE_FULL, "Event queue full; dropped a " + event.type() + " event.");
        }
    }
}
