package com.redstat.plugin.capture;

import com.destroystokyo.paper.event.player.PlayerHandshakeEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Captures only the virtual host from Paper's handshake event. Never reads the
 * socket address / player IP and never touches chat, inventory or the world.
 *
 * <p>Paper 1.21.x (and the 26.x API jars available here) expose this event as
 * {@code com.destroystokyo.paper.event.player.PlayerHandshakeEvent} with
 * {@code getServerHostname()} — verified with {@code javap} against the
 * paper-api jars. Registration is gated on that class being present so a
 * non-Paper fork simply yields no domain instead of failing at enable time.
 */
public final class HandshakeCaptureListener implements Listener {

    private static final String HANDSHAKE_CLASS =
            "com.destroystokyo.paper.event.player.PlayerHandshakeEvent";

    private final HandshakeHosts hosts;

    public HandshakeCaptureListener() {
        this(HandshakeHosts.instance());
    }

    HandshakeCaptureListener(HandshakeHosts hosts) {
        this.hosts = hosts;
    }

    /** Register only when the Paper handshake API exists at runtime. */
    public static void register(Plugin plugin) {
        if (plugin == null || plugin.getServer() == null || !apiAvailable()) {
            return;
        }
        plugin.getServer().getPluginManager().registerEvents(new HandshakeCaptureListener(), plugin);
    }

    private static boolean apiAvailable() {
        try {
            Class.forName(HANDSHAKE_CLASS, false, HandshakeCaptureListener.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHandshake(PlayerHandshakeEvent event) {
        UUID player = event.getUniqueId();
        if (player == null) {
            return;
        }
        String host;
        try {
            host = event.getServerHostname(); // virtual host, not the socket address
        } catch (LinkageError | RuntimeException unavailable) {
            host = HandshakeHosts.reflectiveHostname(event);
        }
        hosts.store(player, host);
    }
}
