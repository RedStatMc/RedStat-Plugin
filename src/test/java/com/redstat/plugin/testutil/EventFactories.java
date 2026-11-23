package com.redstat.plugin.testutil;

import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.util.TimeUtil;

import java.util.UUID;

/**
 * Reusable {@link RedstatEvent} fixtures for the capture and ingest test suites.
 *
 * <p>Every event gets a fresh {@link TimeUtil#newId()} event id and a
 * {@link TimeUtil#nowIso()} timestamp, so event-id dedupe and timestamp ordering
 * behave the same way as in production. No IP/chat/inventory data is included.
 *
 * <p>Agent A can use these alongside its own listener tests; Agent B can use
 * them to build batches whose ids survive retries and disk-buffer re-reads.
 */
public final class EventFactories {

    /** A non-null domain, as a join handshake would supply. */
    public static final String TEST_DOMAIN = "play.example.com";

    private EventFactories() {
    }

    /** A synthetic join event with the standard test domain. */
    public static RedstatEvent joinEvent(UUID playerUuid) {
        return joinEvent(playerUuid, TEST_DOMAIN);
    }

    /** A synthetic join event with an explicit domain (pass null for missing vhost). */
    public static RedstatEvent joinEvent(UUID playerUuid, String domain) {
        return new RedstatEvent("join", TimeUtil.newId(), playerUuid.toString(),
                UUID.randomUUID().toString(), TimeUtil.nowIso(), domain);
    }

    /** A synthetic quit event; quit events carry no domain in the contract. */
    public static RedstatEvent quitEvent(UUID playerUuid) {
        return new RedstatEvent("quit", TimeUtil.newId(), playerUuid.toString(),
                UUID.randomUUID().toString(), TimeUtil.nowIso(), null);
    }
}
