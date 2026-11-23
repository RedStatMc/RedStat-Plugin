package com.redstat.plugin.capture;

import com.redstat.plugin.util.TimeUtil;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe mapping of player UUID to the session id emitted on join. */
public final class SessionRegistry {

    private final Map<UUID, String> sessions = new ConcurrentHashMap<>();

    /** Start (or restart) a session for {@code player}, returning its fresh id. */
    public String start(UUID player) {
        if (player == null) {
            return null;
        }
        String sessionId = TimeUtil.newId();
        sessions.put(player, sessionId);
        return sessionId;
    }

    /** Return and remove the player's session id, or {@code null} if none is known. */
    public String finish(UUID player) {
        return player == null ? null : sessions.remove(player);
    }

    /** Current number of open sessions (mostly useful for diagnostics/tests). */
    public int size() {
        return sessions.size();
    }

    /** Drop all sessions (tests / config reloads). */
    public void clear() {
        sessions.clear();
    }
}
