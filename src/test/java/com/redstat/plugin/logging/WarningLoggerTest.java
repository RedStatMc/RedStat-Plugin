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
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarningLoggerTest {

    private final List<LogRecord> records = new ArrayList<>();
    private final AtomicLong clock = new AtomicLong(0L);
    private WarningLogger warnings;

    @BeforeEach
    void setUp() {
        Logger logger = Logger.getLogger("warning-test-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        warnings = new WarningLogger(logger, 60, clock::get);
    }

    @Test
    void identicalReasonIsLoggedOncePerWindow() {
        warnings.warn("bad-key", "Invalid API key");
        assertEquals(1, records.size());
        assertTrue(records.get(0).getMessage().startsWith("[Redstat]"));

        clock.set(59_999L);
        warnings.warn("bad-key", "Invalid API key");
        assertEquals(1, records.size());

        clock.set(60_000L);
        warnings.warn("bad-key", "Invalid API key");
        assertEquals(2, records.size());
    }

    @Test
    void differentReasonsAreLoggedIndependently() {
        warnings.warn("bad-key", "Invalid API key");
        warnings.warn("api-down", "Ingest endpoint unreachable");
        assertEquals(2, records.size());
        assertEquals("[Redstat] Invalid API key", records.get(0).getMessage());
        assertEquals("[Redstat] Ingest endpoint unreachable", records.get(1).getMessage());
    }

    @Test
    void resetClearsRateLimitState() {
        warnings.warn("bad-key");
        warnings.warn("bad-key");
        assertEquals(1, records.size());

        warnings.reset();
        warnings.warn("bad-key");
        assertEquals(2, records.size());
    }
}
