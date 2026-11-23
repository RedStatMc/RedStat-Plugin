package com.redstat.plugin.tasks;

import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.queue.HeartbeatQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeartbeatTaskTest {

    private HeartbeatQueue queue;
    private final AtomicLong clock = new AtomicLong(1_000L);
    private final List<String> capturedWarnings = new ArrayList<>();
    private WarningLogger warnings;

    @BeforeEach
    void setUp() {
        queue = new HeartbeatQueue(8);
        capturedWarnings.clear();
        clock.set(1_000L);

        Logger logger = Logger.getLogger("heartbeat-test-" + System.nanoTime());
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.ALL);
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                capturedWarnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        handler.setLevel(Level.ALL);
        logger.addHandler(handler);
        warnings = new WarningLogger(logger, 60L, clock::get);
        HeartbeatQueue.instance().clear();
    }

    @Test
    void buildSampleCarriesCountAndIsoTimestamp() {
        HeartbeatTask task = new HeartbeatTask(() -> 7, queue, warnings);

        HeartbeatSample sample = task.buildSample(7);

        assertEquals(7, sample.onlineCount());
        assertDoesNotThrow(() -> Instant.parse(sample.occurredAt()));
    }

    @Test
    void runEnqueuesExactlyOneSamplePerInvocation() {
        HeartbeatTask task = new HeartbeatTask(() -> 42, queue, warnings);

        task.run();
        assertEquals(1, queue.size());
        assertTrue(capturedWarnings.isEmpty(), "accepted samples must not warn");

        task.run();
        assertEquals(2, queue.size());

        List<HeartbeatSample> batch = queue.drain(10);
        assertEquals(2, batch.size());
        assertEquals(42, batch.get(0).onlineCount());
        assertEquals(42, batch.get(1).onlineCount());
        assertDoesNotThrow(() -> Instant.parse(batch.get(0).occurredAt()));
    }

    @Test
    void rejectedSampleEmitsRateLimitedWarning() {
        HeartbeatQueue full = new HeartbeatQueue(1);
        full.offer(new HeartbeatSample(0, "2026-01-01T00:00:00Z"));
        HeartbeatTask task = new HeartbeatTask(() -> 3, full, warnings);

        task.run();
        assertEquals(1, capturedWarnings.size());
        assertTrue(capturedWarnings.get(0).contains("full"));

        // Same 60-second window: no duplicate warning.
        clock.addAndGet(1_000L);
        task.run();
        assertEquals(1, capturedWarnings.size());

        // Next window: one more warning, still no extra sample.
        clock.addAndGet(60_000L);
        task.run();
        assertEquals(2, capturedWarnings.size());
        assertEquals(1, full.size());
    }

    @Test
    void productionConstructorToleratesMissingServer() {
        // No Bukkit server is installed in the unit-test JVM: the count is 0 and
        // the singleton queue receives exactly one sample without throwing.
        new HeartbeatTask(warnings).run();

        assertEquals(1, HeartbeatQueue.instance().size());
        HeartbeatSample sample = HeartbeatQueue.instance().drain(1).get(0);
        assertEquals(0, sample.onlineCount());
        assertDoesNotThrow(() -> Instant.parse(sample.occurredAt()));
    }

    @Test
    void sourceContainsNoDirectBukkitSchedulerCall() throws Exception {
        String taskSource = Files.readString(Path.of(
                "src", "main", "java", "com", "redstat", "plugin", "tasks", "HeartbeatTask.java"));
        String pluginSource = Files.readString(Path.of(
                "src", "main", "java", "com", "redstat", "plugin", "RedstatPlugin.java"));

        for (String source : List.of(taskSource, pluginSource)) {
            assertFalse(source.contains("org.bukkit.scheduler"), "no Bukkit scheduler import");
            assertFalse(source.contains("getScheduler()"), "no direct Bukkit scheduler call");
            assertFalse(source.contains("runTaskTimer"), "timers go through Scheduler.runTimerAsync");
        }
        assertTrue(pluginSource.contains("scheduler.runTimerAsync(new HeartbeatTask(warnings)"));
    }
}
