package com.redstat.plugin.logging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Complementary rate-limit checks for the foundation's {@link WarningLogger}.
 * Uses an injectable clock so window boundaries are deterministic, without
 * sleeps or a running server.
 */
class WarningLoggerBehaviorTest {

    private final List<String> messages = new ArrayList<>();
    private final AtomicLong clock = new AtomicLong(1_000_000L);
    private WarningLogger warnings;

    @BeforeEach
    void setUp() {
        Logger logger = Logger.getLogger("warning-behavior-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                messages.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        warnings = new WarningLogger(logger, 10, clock::get);
    }

    @Test
    void differentReasonsAreIndependentAndInterleaved() {
        warnings.warn("bad-key", "Invalid API key");
        warnings.warn("api-down", "Ingest endpoint unreachable");
        warnings.warn("buffer-full", "Disk buffer full");
        warnings.warn("api-down", "Ingest endpoint unreachable");
        warnings.warn("bad-key", "Invalid API key");

        assertEquals(List.of(
                "[Redstat] Invalid API key",
                "[Redstat] Ingest endpoint unreachable",
                "[Redstat] Disk buffer full"
        ), messages);
    }

    @Test
    void windowBoundarySuppressesBeforeAndEmitsAtBoundary() {
        warnings.warn("api-down", "Ingest endpoint unreachable");
        assertEquals(1, messages.size());

        clock.set(1_009_999L); // 9999 ms after the first warning
        warnings.warn("api-down", "Ingest endpoint unreachable");
        assertEquals(1, messages.size());

        clock.set(1_010_000L); // exactly one window later
        warnings.warn("api-down", "Ingest endpoint unreachable");
        assertEquals(2, messages.size());

        clock.set(1_019_999L);
        warnings.warn("api-down", "Ingest endpoint unreachable");
        assertEquals(2, messages.size());

        clock.set(1_020_000L);
        warnings.warn("api-down", "Ingest endpoint unreachable");
        assertEquals(3, messages.size());
    }

    @Test
    void resetClearsEveryReasonNotJustOne() {
        warnings.warn("bad-key", "Invalid API key");
        warnings.warn("api-down", "Ingest endpoint unreachable");
        assertEquals(2, messages.size());

        warnings.reset();
        warnings.warn("bad-key", "Invalid API key");
        warnings.warn("api-down", "Ingest endpoint unreachable");
        warnings.warn("bad-key", "Invalid API key");

        assertEquals(4, messages.size());
        assertEquals("[Redstat] Invalid API key", messages.get(2));
        assertEquals("[Redstat] Ingest endpoint unreachable", messages.get(3));
    }

    @Test
    void zeroWindowLogsEveryTime() {
        Logger logger = Logger.getLogger("warning-zero-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        List<String> zeroMessages = new ArrayList<>();
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                zeroMessages.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        WarningLogger noWindow = new WarningLogger(logger, 0, clock::get);

        noWindow.warn("reason", "message");
        noWindow.warn("reason", "message");

        assertEquals(2, zeroMessages.size());
    }

    @Test
    void formattedMessagesNeverContainTheApiKey() {
        String apiKey = "sk-supersecret-0123456789"; // held only by the caller, never passed in
        warnings.warn("bad-key", "Invalid API key");

        assertEquals(1, messages.size());
        String formatted = messages.get(0);
        assertEquals("[Redstat] Invalid API key", formatted);
        assertFalse(formatted.contains(apiKey));
        assertFalse(formatted.contains("X-API-Key"));
        assertTrue(formatted.startsWith("[Redstat] "));
    }
}
