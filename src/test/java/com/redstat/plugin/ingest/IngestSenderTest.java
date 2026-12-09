package com.redstat.plugin.ingest;

import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.queue.HeartbeatQueue;
import com.redstat.plugin.testutil.PluginFakes;
import com.redstat.plugin.testutil.WarningCapture;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IngestSenderTest {

    private static final String KEY = "sk_sender_4c3b2a1908d7e6f5";

    @TempDir
    Path tempDir;

    private WarningCapture capture;
    private ConfigManager config;
    private FakeTransport transport;
    private List<Long> sleeps;
    private DiskBuffer diskBuffer;
    private IngestClient client;
    private IngestSender sender;

    @BeforeEach
    void setUp() {
        EventQueue.instance().clear();
        HeartbeatQueue.instance().clear();
        capture = new WarningCapture();
        config = new ConfigManager(PluginFakes.plugin(
                new YamlConfiguration(), tempDir, new AtomicInteger()));
        config.load();
        config.set("api.base-url", "https://ingest.example.test");
        config.set("api.key", KEY);
        config.set("retry.max-attempts", 3);
        config.set("retry.base-delay-ms", 20L);
        config.set("ingest.batch-size", 2);
        sleeps = new ArrayList<>();
        transport = new FakeTransport();
        diskBuffer = new DiskBuffer(tempDir.resolve("events.jsonl"), 1024L * 1024L,
                capture.warnings());
        sender = newSender();
    }

    @AfterEach
    void tearDown() {
        EventQueue.instance().clear();
        HeartbeatQueue.instance().clear();
    }

    private IngestSender newSender() {
        return newSender(capture.warnings());
    }

    private IngestSender newSender(WarningLogger warnings) {
        client = new IngestClient(config.getBaseUrl(), config.getApiKey(), transport,
                new RetryPolicy(config.getMaxAttempts(), config.getBaseDelayMs(), sleeps::add),
                warnings);
        return new IngestSender(client, config, warnings, diskBuffer,
                EventQueue.instance(), HeartbeatQueue.instance());
    }

    private static RedstatEvent event(String id) {
        return new RedstatEvent("join", id, "00000000-0000-0000-0000-000000000001",
                "session-" + id, "2026-01-01T00:00:00Z", null, Map.of());
    }

    @Test
    void successfulSendRemovesEventFromQueueAndNeverBuffersIt() {
        EventQueue.instance().offer(event("evt-0301"));
        transport.respond(new HttpTransport.HttpResponse(202, "{}"));

        sender.run();

        assertEquals(0, EventQueue.instance().size());
        assertEquals(0, diskBuffer.size());
        assertEquals(1, transport.requestCount());
        assertTrue(transport.request(0).body().contains("evt-0301"));
    }

    @Test
    void flushAllDrainsEveryBatchAndDiskBuffer() {
        for (int i = 0; i < 5; i++) {
            EventQueue.instance().offer(event("evt-dump-" + i));
        }
        // Simulate a restart-buffered event too; dump must reload and send it.
        diskBuffer.append(event("evt-disk-1"));
        transport.respond(new HttpTransport.HttpResponse(202, "{}"),
                new HttpTransport.HttpResponse(202, "{}"),
                new HttpTransport.HttpResponse(202, "{}"),
                new HttpTransport.HttpResponse(202, "{}"));

        int iterations = sender.flushAll();

        assertTrue(iterations >= 3);
        assertEquals(0, EventQueue.instance().size());
        assertEquals(0, diskBuffer.size());
        assertEquals(3, transport.requestCount());
    }

    @Test
    void retryableFailureKeepsEventIdUntilSuccess() {
        EventQueue.instance().offer(event("evt-0302"));
        AtomicReference<String> bodyDuringRequest = new AtomicReference<>();
        transport.onSend(() -> bodyDuringRequest.set(transport.request(0).body()))
                .respond(new HttpTransport.HttpResponse(429, "{}"),
                        new HttpTransport.HttpResponse(202, "{}"));

        sender.run();

        assertTrue(bodyDuringRequest.get().contains("evt-0302"));
        assertEquals(2, transport.requestCount());
        assertEquals(0, EventQueue.instance().size());
        assertEquals(0, diskBuffer.size(), "a retried success must not be buffered");
        assertEquals(List.of(20L), sleeps);
    }

    @Test
    void finalFailureMovesEventToDiskWithOriginalId() {
        config.set("retry.max-attempts", 1);
        sender = newSender();
        EventQueue.instance().offer(event("evt-0303"));
        transport.respond(new HttpTransport.HttpResponse(500, "{}"));

        sender.run();

        assertEquals(0, EventQueue.instance().size());
        assertEquals(1, diskBuffer.size());
        assertEquals(1, transport.requestCount());
        assertEquals(List.of(), sleeps);
        assertEquals("evt-0303", bufferedEventId());
    }

    @Test
    void bufferedEventsAreRetriedAutomaticallyAfterAnOutage() {
        config.set("retry.max-attempts", 1);
        sender = newSender();
        EventQueue.instance().offer(event("evt-recover"));
        transport.respond(new HttpTransport.HttpResponse(503, "{}"),
                new HttpTransport.HttpResponse(202, "{}"));

        sender.run();
        assertEquals(1, diskBuffer.size(), "a transient failure must stay durable");
        assertEquals(0, EventQueue.instance().size());

        sender.retryBufferedEventsIfDue(System.currentTimeMillis() + 60_001L);
        assertEquals(0, diskBuffer.size(), "the retry must take ownership of the buffer");
        assertEquals(1, EventQueue.instance().size());

        sender.run();
        assertEquals(0, EventQueue.instance().size());
        assertEquals(2, transport.requestCount());
        assertTrue(transport.request(1).body().contains("evt-recover"));
    }

    @Test
    void bufferedRetryDoesNotRunBeforeItsInterval() {
        diskBuffer.append(event("evt-not-yet"));
        sender.retryBufferedEventsIfDue(System.currentTimeMillis());

        assertEquals(1, diskBuffer.size());
        assertEquals(0, EventQueue.instance().size());
    }

    @Test
    void permanent4xxIsDiscardedNotBufferedAndWarnsOncePerWindow() {
        // A 60-second window: repeated permanent failures must emit one warning.
        sender = newSender(new WarningLogger(capture.logger, 60L));
        transport.respond(new HttpTransport.HttpResponse(400, "{}"));

        for (int i = 0; i < 3; i++) {
            EventQueue.instance().offer(event("evt-perm-" + i));
            sender.run();
        }

        assertEquals(3, transport.requestCount());
        assertEquals(0, EventQueue.instance().size());
        assertEquals(0, diskBuffer.size(), "a permanent 4xx must never be buffered");
        assertFalse(client.isKeyInvalid(), "4xx must not latch the key as invalid");
        assertEquals(1, capture.messages().stream()
                .filter(message -> message.contains("Ingest request permanently rejected")).count());
        assertEquals(1, capture.messages().stream()
                .filter(message -> message.contains("Discarded")).count());
    }

    @Test
    void retryableFailureAfterPermanentOneStillBuffersBatch() {
        config.set("retry.max-attempts", 1);
        sender = newSender();
        EventQueue.instance().offer(event("evt-mixed-1"));
        transport.respond(new HttpTransport.HttpResponse(400, "{}"));

        sender.run();
        assertEquals(0, diskBuffer.size());

        EventQueue.instance().offer(event("evt-mixed-2"));
        transport.respond(new HttpTransport.HttpResponse(503, "{}"));
        sender.run();

        assertEquals(1, diskBuffer.size(), "retryable failures must stay durable");
        assertFalse(client.isPermanentFailure());
    }

    @Test
    void heartbeat400IsDiscardedNotRequeued() {
        sender = newSender();
        HeartbeatQueue.instance().offer(new HeartbeatSample(9, "2026-01-01T00:00:00Z"));
        transport.respond(new HttpTransport.HttpResponse(400, "{}"));

        sender.run();

        assertEquals(1, transport.requestCount());
        assertEquals(0, HeartbeatQueue.instance().size(), "a 400 heartbeat must not loop forever");
        assertTrue(capture.contains("Discarded"));
    }

    private String bufferedEventId() {
        String line;
        try {
            line = java.nio.file.Files.readAllLines(diskBuffer.file(), java.nio.charset.StandardCharsets.UTF_8)
                    .get(0);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return com.google.gson.JsonParser.parseString(line).getAsJsonObject()
                .get("event_id").getAsString();
    }

    @Test
    void batchSizeIsHonouredAndCappedAtApiMaximum() {
        config.set("ingest.batch-size", 100_000);
        sender = newSender();
        for (int i = 0; i < 3; i++) {
            EventQueue.instance().offer(event("evt-04" + i));
        }
        transport.respond(new HttpTransport.HttpResponse(202, "{}"));

        sender.run();

        assertEquals(0, EventQueue.instance().size());
        assertEquals(1, transport.requestCount());
        int bodyEvents = transport.request(0).body().split("\"event_id\"", -1).length - 1;
        assertEquals(3, bodyEvents);
    }

    @Test
    void heartbeatsAreSentOnePerRequest() {
        HeartbeatQueue.instance().offer(new HeartbeatSample(7, "2026-01-01T00:00:00Z"));
        transport.respond(new HttpTransport.HttpResponse(202, "{}"));

        sender.run();

        assertEquals(0, HeartbeatQueue.instance().size());
        assertEquals(1, transport.requestCount());
        assertEquals("/v1/ingest/heartbeat", transport.request(0).url().getPath());
        assertTrue(transport.request(0).body().contains("\"online_count\":7"));
    }

    @Test
    void missingKeySkipsNetworkAndLeavesEverythingQueued() {
        config.set("api.key", "");
        sender = newSender();
        EventQueue.instance().offer(event("evt-0501"));
        HeartbeatQueue.instance().offer(new HeartbeatSample(1, "2026-01-01T00:00:00Z"));

        sender.run();

        assertEquals(0, transport.requestCount());
        assertEquals(1, EventQueue.instance().size());
        assertEquals(1, HeartbeatQueue.instance().size());
        assertEquals(0, diskBuffer.size());
        assertTrue(capture.contains("not configured"));
    }

    @Test
    void invalidKeyStopsFutureSendsUntilConfiguredKeyChanges() {
        EventQueue.instance().offer(event("evt-0601"));
        transport.respond(new HttpTransport.HttpResponse(401, "{}"));
        sender.run();
        assertEquals(1, transport.requestCount());
        assertEquals(1, diskBuffer.size());

        EventQueue.instance().offer(event("evt-0602"));
        sender.run();
        assertEquals(1, transport.requestCount(), "no further requests after 401");
        assertEquals(1, EventQueue.instance().size(), "event stays queued while key is invalid");
        assertTrue(capture.contains("invalid"));

        config.set("api.key", KEY + "_new");
        sender = newSender();
        transport.respond(new HttpTransport.HttpResponse(202, "{}"));
        sender.run();
        assertEquals(2, transport.requestCount());
        assertEquals(0, EventQueue.instance().size());
        assertFalse(capture.messages().stream().anyMatch(m -> m.contains(KEY)));
    }

    @Test
    void shutdownFlushPersistsQueueWithoutNetwork() {
        EventQueue.instance().offer(event("evt-0701"));

        sender.drainToDiskBuffer();

        assertEquals(0, EventQueue.instance().size());
        assertEquals(1, diskBuffer.size());
        assertEquals(0, transport.requestCount());
    }
}
