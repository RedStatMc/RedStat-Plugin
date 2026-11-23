package com.redstat.plugin.capture;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small thread-safe hand-off of the handshake virtual host from Paper's login
 * thread to the player's join event. Keyed by player UUID, never by address.
 *
 * <p>A {@code ConcurrentHashMap} cannot hold null values, so a missing or
 * unusable hostname is recorded as absence and {@link #take(UUID)} returns
 * {@code null} — the same result as storing a null host.
 */
public final class HandshakeHosts {

    private static final HandshakeHosts INSTANCE = new HandshakeHosts();

    private final ConcurrentHashMap<UUID, String> hosts = new ConcurrentHashMap<>();

    public static HandshakeHosts instance() {
        return INSTANCE;
    }

    /**
     * Store a raw handshake hostname for later pickup. IP literals are skipped:
     * a proxy can rewrite the handshake hostname into an address, and this
     * plugin never captures IP data.
     */
    public void store(UUID player, String host) {
        if (player == null || host == null || host.isBlank() || isIpLiteral(host)) {
            return; // absence (take() == null) represents a null/unusable host
        }
        hosts.put(player, host);
    }

    /** Remove and return the stored host, or {@code null} if none was recorded. */
    public String take(UUID player) {
        return player == null ? null : hosts.remove(player);
    }

    public int size() {
        return hosts.size();
    }

    public void clear() {
        hosts.clear();
    }

    /**
     * Narrow reflective fallback if the direct Paper getter is unavailable at
     * runtime: try only the two known hostname getters. Returns {@code null} on
     * any failure, so the caller records no domain.
     */
    static String reflectiveHostname(Object event) {
        if (event == null) {
            return null;
        }
        for (String getter : new String[]{"getServerHostname", "getHostname"}) {
            try {
                Method method = event.getClass().getMethod(getter);
                Object value = method.invoke(event);
                if (value instanceof String hostname) {
                    return hostname;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Try the next known getter; ultimately return null.
            }
        }
        return null;
    }

    /** Conservative check for IPv4/IPv6 literals (no DNS lookups, no I/O). */
    private static boolean isIpLiteral(String raw) {
        if (raw == null) {
            return false;
        }
        String value = raw.trim();
        if (value.startsWith("[")) {
            int close = value.indexOf(']');
            if (close < 0) {
                return false;
            }
            value = value.substring(1, close);
        } else {
            int firstColon = value.indexOf(':');
            int lastColon = value.lastIndexOf(':');
            if (firstColon >= 0 && firstColon == lastColon) {
                value = value.substring(0, firstColon); // strip :port
            }
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length == 4) {
            boolean numeric = true;
            for (String part : parts) {
                if (part.isEmpty()) {
                    numeric = false;
                    break;
                }
                for (int i = 0; i < part.length(); i++) {
                    if (!Character.isDigit(part.charAt(i))) {
                        numeric = false;
                        break;
                    }
                }
                if (!numeric) {
                    break;
                }
            }
            if (numeric) {
                return true;
            }
        }
        return value.indexOf(':') >= 0
                && value.indexOf(':') != value.lastIndexOf(':')
                && value.matches("[0-9a-fA-F:.]+");
    }
}
