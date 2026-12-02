package com.redstat.plugin.performance;

import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.ingest.HttpTransport;
import com.redstat.plugin.ingest.IngestClient;
import com.redstat.plugin.ingest.RetryPolicy;
import com.redstat.plugin.model.PerformanceSample;
import com.redstat.plugin.scheduler.Scheduler;
import com.redstat.plugin.testutil.PluginFakes;
import com.redstat.plugin.testutil.WarningCapture;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceSchedulerTest {

    @TempDir
    Path tempDir;

    private ConfigManager config;
    private RecordingScheduler scheduler;
    private RecordingTransport transport;
    private WarningCapture capture;
    private PerformanceAggregator aggregator;

    @BeforeEach
    void setUp() {
        config = new ConfigManager(PluginFakes.plugin(new YamlConfiguration(), tempDir, null));
        config.load();
        // The scheduler must use the configured key, not a stale client key.
        config.set("api.key", "sk_test");
        scheduler = new RecordingScheduler();
        transport = new RecordingTransport();
        capture = new WarningCapture();
        aggregator = testAggregator();
    }

    @Test
    void startRegistersTimersThroughTheSchedulerAbstraction() {
        PerformanceScheduler performance = performance();

        performance.start();

        assertEquals(5, scheduler.timers.size(), "tick, summary, jvm, gc and send timers");
        assertEquals(20L, scheduler.timers.get(0).delayTicks());
        assertEquals(300L, scheduler.timers.get(1).periodTicks());
        assertEquals(300L, scheduler.timers.get(2).periodTicks());
        assertEquals(600L, scheduler.timers.get(3).periodTicks());
        assertEquals(300L, scheduler.timers.get(4).periodTicks());
        assertTrue(performance.enabled());
        assertEquals("paper", performance.platform());
    }

    @Test
    void disabledConfigurationRegistersNoTimers() {
        config.set("performance.enabled", false);

        performance().start();

        assertTrue(scheduler.timers.isEmpty());
        assertTrue(scheduler.async.isEmpty());
    }

    @Test
    void startupSendsExactlyOneInitialSample() {
        PerformanceScheduler performance = performance();

        performance.start();
        scheduler.runAsyncOnly();

        assertEquals(1, performance.sent());
        assertEquals(0, performance.queued());
    }

    @Test
    void disabledEntityAndChunkTogglesRegisterNoUnusedAdvancedTimers() {
        config.set("performance.advanced.enabled", true);
        config.set("performance.entities.enabled", false);
        config.set("performance.chunks.enabled", false);

        performance().start();

        // Tick, summary, JVM, GC, send and world only.
        assertEquals(6, scheduler.timers.size());
    }

    @Test
    void foliaAdvancedConfigurationRegistersNoCrossRegionTimers() {
        config.set("performance.advanced.enabled", true);
        scheduler = new RecordingScheduler(true);

        PerformanceScheduler performance = new PerformanceScheduler(config, scheduler,
                capture.warnings(), ingestClient(), aggregator);
        performance.start();

        // Tick, summary, JVM, GC and send only: world/entity/chunk collection is
        // unavailable on Folia and must not be scheduled at all.
        assertEquals(5, scheduler.timers.size());
    }

    @Test
    void sendUsesTheCurrentConfiguredKeyAfterAKeyChange() {
        config.set("api.key", "sk_new");
        PerformanceScheduler performance = performance();

        performance.start();
        scheduler.runTimersOnce();

        assertEquals("sk_new", transport.headers.get("X-API-Key"));
        assertFalse(transport.body.contains("sk_test"));
    }

    @Test
    void missingKeyRetainsTheQueueAndANewKeyUnblocksIt() {
        config.set("api.key", "");
        PerformanceScheduler performance = performance();

        performance.start();
        scheduler.runTimersOnce();

        assertEquals(0, transport.calls);
        assertTrue(performance.queued() >= 1, "missing key must not discard samples");
        assertEquals(0, performance.sent());

        config.set("api.key", "sk_fixed");
        scheduler.runTimersOnce();

        assertTrue(performance.sent() >= 1);
        assertEquals("sk_fixed", transport.headers.get("X-API-Key"));
    }

    @Test
    void permanentRejectionDiscardsTheBatchWithAWarning() {
        for (int i = 0; i < 8; i++) {
            transport.respondWith(new HttpTransport.HttpResponse(400, "{}"));
        }
        PerformanceScheduler performance = performance();

        performance.start();
        scheduler.runTimersOnce();

        assertEquals(0, performance.queued(), "a permanent 4xx must not be retried");
        assertEquals(0, performance.sent());
        assertTrue(capture.contains("permanently rejected"));
    }

    @Test
    void stopFlushesQueuedSamplesWithoutLeavingThemStuck() {
        transport.respondWith(new HttpTransport.HttpResponse(500, "{}"));
        PerformanceScheduler performance = performance();
        performance.start();
        scheduler.runAsyncOnly();
        assertTrue(performance.queued() >= 1);

        performance.stop();
        scheduler.runAsyncOnly();

        assertEquals(0, performance.queued());
        assertTrue(performance.sent() >= 1);
    }

    @Test
    void timersCollectAndBatchSamplesOverTheSharedIngestClient() {
        PerformanceScheduler performance = performance();
        performance.start();

        scheduler.runTimersOnce();

        // One initial send on startup + one scheduled send once timers fire.
        assertEquals(2, performance.sent());
        assertEquals(0, performance.queued());
        assertEquals("/v1/ingest/performance", transport.path);
        assertEquals("POST", transport.method);
        assertTrue(transport.body.contains("\"samples\""));
        assertTrue(transport.body.contains("event-test"));
        assertTrue(transport.body.contains("mspt"));
        assertFalse(transport.body.contains("api.key"));
        assertFalse(transport.body.contains("\"ip\""));
        assertFalse(transport.body.contains("sk_test"));
        assertTrue(capture.messages().isEmpty());
    }

    @Test
    void retryableFailureKeepsTheBoundedQueueAndWarns() {
        // Every attempt (including retries and the startup send) sees a failure.
        for (int i = 0; i < 16; i++) {
            transport.respondWith(new HttpTransport.HttpResponse(500, "{}"));
        }
        PerformanceScheduler performance = performance();
        performance.start();

        scheduler.runTimersOnce();

        assertEquals(0, performance.sent());
        // Failed sends keep samples in the bounded queue; retryable, nothing discarded.
        assertTrue(performance.queued() >= 1, "failures keep the bounded queue");
        assertTrue(capture.contains("could not be sent"), "failures degrade to warnings");
        assertFalse(capture.messages().stream().anyMatch(message -> message.contains("sk_test")));
    }

    @Test
    void sourceNeverBlocksATickThreadOrDuplicatesHttp() throws IOException {
        String source = Files.readString(Path.of("src", "main", "java", "com", "redstat",
                "plugin", "performance", "PerformanceScheduler.java"));
        assertFalse(source.contains("Thread.sleep"));
        assertFalse(source.contains("org.bukkit.scheduler"));
        assertFalse(source.contains("getScheduler()"));
        assertFalse(source.contains("HttpClient"));
        assertTrue(source.contains("scheduler.runTimerAsync"));
        assertTrue(source.contains("scheduler.runAsync"));
        assertTrue(source.contains("ingestClient.sendPerformance"));
    }

    private PerformanceScheduler performance() {
        return new PerformanceScheduler(config, scheduler, capture.warnings(),
                ingestClient(), aggregator);
    }

    private IngestClient ingestClient() {
        return new IngestClient("https://api.test", "sk_test", transport,
                new RetryPolicy(1, 0L), capture.warnings());
    }

    private static PerformanceAggregator testAggregator() {
        PaperPerformanceProvider provider = new PaperPerformanceProvider(() ->
                new PaperPerformanceProvider.RawTicks(
                        new double[]{20d, 19d, 18d}, new long[]{50_000_000L}, 12.5d));
        Supplier<Collection<World>> forbidden = () -> {
            throw new AssertionError("advanced collection is off in these tests");
        };
        PerformancePayloadBuilder builder = new PerformancePayloadBuilder(
                () -> Map.of("online_players", 2, "version", "test"),
                () -> "event-test", () -> "2026-01-01T00:00:00Z");
        return new PerformanceAggregator(
                new TickSampler(), provider,
                new JvmMetricsCollector(null, List.of(), null, null),
                new GcMetricsCollector(List.of()),
                new WorldMetricsCollector(false, false, forbidden, null),
                new EntityMetricsCollector(false, false, false, forbidden, null),
                new ChunkMetricsCollector(false, false, false, forbidden, null),
                builder);
    }

    private record Timer(Runnable task, long delayTicks, long periodTicks) {
    }

    private static final class RecordingScheduler implements Scheduler {
        private final List<Timer> timers = new ArrayList<>();
        private final List<Runnable> async = new ArrayList<>();
        private final List<HttpTransport.HttpResponse> responses = new ArrayList<>();
        private final boolean folia;

        private RecordingScheduler() {
            this(false);
        }

        private RecordingScheduler(boolean folia) {
            this.folia = folia;
        }

        @Override
        public void runAsync(Runnable task) {
            if (folia) {
                throw new AssertionError("Folia scheduler must not be called for async work");
            }
            async.add(task);
        }

        @Override
        public void runTimerAsync(Runnable task, long delayTicks, long periodTicks) {
            timers.add(new Timer(task, delayTicks, periodTicks));
        }

        @Override
        public void runOnRegion(Runnable task) {
            if (folia) {
                throw new AssertionError("cross-region collection must not be scheduled on Folia");
            }
            // Match Paper: execute synchronously for deterministic tests.
            task.run();
        }

        @Override
        public boolean isFolia() {
            return folia;
        }

        private void runTimersOnce() {
            for (Timer timer : List.copyOf(timers)) {
                timer.task().run();
            }
            runAsyncOnly();
        }

        private void runAsyncOnly() {
            for (Runnable task : List.copyOf(async)) {
                task.run();
            }
            async.clear();
        }
    }

    private static final class RecordingTransport implements HttpTransport {
        private String method;
        private String path;
        private String body;
        private Map<String, String> headers = Map.of();
        private int calls;
        private final List<HttpTransport.HttpResponse> scripted = new ArrayList<>();

        @Override
        public HttpResponse send(String method, URI url, Map<String, String> headers, String body)
                throws IOException {
            this.method = method;
            this.path = url.getPath();
            this.body = body;
            this.headers = headers;
            this.calls++;
            if (scripted.isEmpty()) {
                return new HttpResponse(202, "{}");
            }
            return scripted.remove(0);
        }

        private void respondWith(HttpTransport.HttpResponse response) {
            scripted.add(response);
        }
    }
}
