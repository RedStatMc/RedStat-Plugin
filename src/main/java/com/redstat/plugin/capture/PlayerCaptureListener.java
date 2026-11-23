package com.redstat.plugin.capture;

import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.util.TimeUtil;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Emits one {@code join} and one {@code quit} event per player session.
 *
 * <p>Handlers only validate, normalize and enqueue: no network, disk I/O,
 * sleeps or world mutation. No IP, chat or inventory data is ever read.
 */
public final class PlayerCaptureListener implements Listener {

    private static final String WARN_QUEUE_FULL = "capture-queue-full";
    private static final String WARN_UNKNOWN_SESSION = "capture-quit-without-session";

    private final EventQueue queue;
    private final WarningLogger warnings;
    private final SessionRegistry sessions;
    private final HandshakeHosts hosts;

    /** Convenience constructor used by the plugin: shared queue + warning logger. */
    public PlayerCaptureListener(EventQueue queue, WarningLogger warnings) {
        this(queue, warnings, new SessionRegistry(), HandshakeHosts.instance());
    }

    public PlayerCaptureListener(EventQueue queue, WarningLogger warnings,
                                 SessionRegistry sessions, HandshakeHosts hosts) {
        this.queue = Objects.requireNonNull(queue, "queue");
        this.warnings = Objects.requireNonNull(warnings, "warnings");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.hosts = Objects.requireNonNull(hosts, "hosts");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        UUID player = event.getPlayer().getUniqueId();
        enqueue(buildJoinEvent(player, hosts.take(player)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID player = event.getPlayer().getUniqueId();
        hosts.take(player); // discard a stale handshake entry, if any
        enqueue(buildQuitEvent(player));
    }

    /** Testable core of the join handler: host is normalized, session started. */
    RedstatEvent buildJoinEvent(UUID player, String host) {
        return new RedstatEvent("join", TimeUtil.newId(), player.toString(),
                sessions.start(player), TimeUtil.nowIso(), DomainUtil.normalize(host), Map.of());
    }

    /** Testable core of the quit handler: domain null, session finished. */
    RedstatEvent buildQuitEvent(UUID player) {
        String sessionId = sessions.finish(player);
        if (sessionId == null) {
            // Plugin enabled mid-session: keep a well-formed event (session_id is required).
            sessionId = TimeUtil.newId();
            warnings.warn(WARN_UNKNOWN_SESSION,
                    "Player quit without a recorded join session; generated a fresh session id.");
        }
        return new RedstatEvent("quit", TimeUtil.newId(), player.toString(),
                sessionId, TimeUtil.nowIso(), null, Map.of());
    }

    /** The single enqueue path, with a rate-limited warning on rejection. */
    void enqueue(RedstatEvent event) {
        if (!queue.offer(event)) {
            warnings.warn(WARN_QUEUE_FULL, "Event queue full; dropped a " + event.type() + " event.");
        }
    }
}
