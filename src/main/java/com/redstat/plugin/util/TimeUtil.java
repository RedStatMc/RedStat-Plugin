package com.redstat.plugin.util;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/** Clock helpers matching the ingest contract's ISO-8601 UTC timestamps. */
public final class TimeUtil {

    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT;

    private TimeUtil() {
    }

    /** Current time as an ISO-8601 UTC instant, e.g. {@code 2026-11-23T12:34:56.789Z}. */
    public static String nowIso() {
        return toIso(Instant.now());
    }

    /** Format an {@link Instant} as ISO-8601 UTC. */
    public static String toIso(Instant instant) {
        return ISO_UTC.format(instant);
    }

    /** A fresh UUID string, generated once at capture time and kept across retries. */
    public static String newId() {
        return UUID.randomUUID().toString();
    }
}
