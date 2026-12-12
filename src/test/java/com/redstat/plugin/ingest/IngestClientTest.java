package com.redstat.plugin.ingest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.testutil.PluginFakes;
import com.redstat.plugin.testutil.WarningCapture;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IngestClientTest {

    /** Never printed to the test output: only compared against captured headers. */
    private static final String KEY = "sk_test_9f8e7d6c5b4a3210";

    @TempDir
    Path tempDir;

    private WarningCapture capture;
    private ConfigManager config;
    private FakeTransport transport;
    private List<Long> sleeps;

    @BeforeEach
    void setUp() {
        capture = new WarningCapture();
        config = new ConfigManager(PluginFakes.plugin(
                new YamlConfiguration(), tempDir, new AtomicInteger()));
        config.load();
        config.set("api.key", KEY);
        config.set("retry.max-attempts", 3);
        config.set("retry.base-delay-ms", 100L);
        transport = new FakeTransport();
        sleeps = new ArrayList<>();
    }

    private IngestClient client() {
        return new IngestClient(config.getApiKey(), transport,
                new RetryPolicy(config.getMaxAttempts(), config.getBaseDelayMs(), sleeps::add),
                capture.warnings());
    }

    private static RedstatEvent event() {
        return new RedstatEvent("join", "evt-001", "00000000-0000-0000-0000-000000000001",
                "session-1", "2026-01-01T00:00:00Z", "hub.example.test", Map.of("via", "test"));
    }

    @Test
    void validateParsesDataCachesSuccessAndSendsKeyHeader() {
        transport.respond(new HttpTransport.HttpResponse(200, """
                {"data":{"server_id":"srv-1","workspace_id":"ws-1","name":"Alpha",
                "platform":"PAPER","plan":"pro","status":"active",
                "limits":{"events_per_minute":1000}}}
                """));

        IngestClient client = client();
        IngestClient.ValidationResult result = client.validateKey();
        assertTrue(result.success());
        assertEquals("srv-1", result.serverId());
        assertEquals("ws-1", result.workspaceId());
        assertEquals("Alpha", result.name());
        assertEquals("PAPER", result.platform());
        assertEquals("pro", result.plan());
        assertEquals("active", result.status());
        assertEquals(1000.0, ((Number) result.limits().get("events_per_minute")).doubleValue());

        // Cached: no second request.
        assertTrue(client.validateKey().success());
        assertEquals(1, transport.requestCount());

        FakeTransport.Request request = transport.request(0);
        assertEquals("GET", request.method());
        assertEquals("/v1/ingest/validate", request.url().getPath());
        assertEquals(config.getApiKey(), request.headers().get("X-API-Key"));
        assertEquals("validated", client.lastResult());
    }

    @Test
    void validateOn401MarksKeyInvalidAndNeverThrows() {
        transport.respond(new HttpTransport.HttpResponse(401, "{}"));
        IngestClient client = client();

        IngestClient.ValidationResult result = client.validateKey();
        assertFalse(result.success());
        assertEquals("invalid_key", result.reason());
        assertTrue(client.isKeyInvalid());
        assertFalse(client.sendEvents(List.of(event())));
        assertEquals(1, transport.requestCount());
        assertTrue(capture.contains("rejected"));
        assertFalse(joinWarnings().contains(KEY));
    }

    @Test
    void sendEventsPostsExactEnvelopeWithKeyAndNoIp() {
        transport.respond(new HttpTransport.HttpResponse(202, "{\"data\":{}}"));
        IngestClient client = client();

        assertTrue(client.sendEvents(List.of(event())));
        FakeTransport.Request request = transport.request(0);
        assertEquals("POST", request.method());
        assertEquals("api.redstats.pro", request.url().getHost(),
                "production telemetry must always use the fixed endpoint");
        assertEquals("/v1/ingest/events", request.url().getPath());
        assertEquals(config.getApiKey(), request.headers().get("X-API-Key"));
        assertEquals("application/json", request.headers().get("Content-Type"));
        assertEquals("http_202", client.lastResult());

        JsonObject root = JsonParser.parseString(request.body()).getAsJsonObject();
        JsonArray events = root.getAsJsonArray("events");
        assertEquals(1, events.size());
        JsonObject event = events.get(0).getAsJsonObject();
        assertTrue(event.has("type"));
        assertTrue(event.has("event_id"));
        assertTrue(event.has("player_uuid"));
        assertTrue(event.has("session_id"));
        assertTrue(event.has("occurred_at"));
        assertEquals("evt-001", event.get("event_id").getAsString());
        assertFalse(event.keySet().contains("ip"));
        assertEquals(1, root.keySet().size());
        assertFalse(joinWarnings().contains(KEY));
    }

    @Test
    void sendEventsOn400IsNotRetried() {
        transport.respond(new HttpTransport.HttpResponse(400, "{}"));
        IngestClient client = client();

        assertFalse(client.sendEvents(List.of(event())));
        assertEquals(1, transport.requestCount());
        assertTrue(sleeps.isEmpty());
        assertEquals("http_400", client.lastResult());
    }

    @Test
    void permanent4xxIsTerminalClearedBySuccessAndNeverBufferedForever() {
        transport.respond(new HttpTransport.HttpResponse(422, "{}"));
        IngestClient client = client();

        assertEquals(IngestClient.SendOutcome.PERMANENT,
                client.sendEventsOutcome(List.of(event())));
        assertTrue(client.isPermanentFailure());
        assertTrue(capture.contains("permanently rejected"));
        assertEquals(1, transport.requestCount(), "no retry sleep or backoff for a 4xx");
        assertTrue(sleeps.isEmpty());

        // A valid batch succeeds and resets the terminal latch.
        transport.respond(new HttpTransport.HttpResponse(202, "{}"));
        assertTrue(client.sendEvents(List.of(event())));
        assertFalse(client.isPermanentFailure());
        assertEquals("http_202", client.lastResult());
    }

    @Test
    void retryableFailuresAreNeverMarkedPermanent() {
        transport.respond(new HttpTransport.HttpResponse(500, "{}"),
                new HttpTransport.HttpResponse(503, "{}"),
                new HttpTransport.HttpResponse(429, "{}"));
        IngestClient client = client();

        assertFalse(client.sendEvents(List.of(event())));
        assertFalse(client.isPermanentFailure());
        transport.respond(new HttpTransport.HttpResponse(500, "{}"),
                new HttpTransport.HttpResponse(503, "{}"),
                new HttpTransport.HttpResponse(429, "{}"));
        assertEquals(IngestClient.SendOutcome.RETRYABLE, client.sendEventsOutcome(List.of(event())));
        assertFalse(client.isPermanentFailure());
        assertFalse(capture.contains("permanently rejected"));
    }

    @Test
    void changingKeyClearsPermanentFailureLatch() {
        transport.respond(new HttpTransport.HttpResponse(400, "{}"));
        IngestClient client = client();
        assertFalse(client.sendEvents(List.of(event())));
        assertTrue(client.isPermanentFailure());

        client.setKey(KEY + "_rotated");
        assertFalse(client.isPermanentFailure());
    }

    @Test
    void sendEventsOn401WarnsOnceAndStopsUntilKeyChanges() {
        transport.respond(new HttpTransport.HttpResponse(403, "{}"));
        IngestClient client = client();

        assertFalse(client.sendEvents(List.of(event())));
        assertFalse(client.sendEvents(List.of(event())));
        assertEquals(1, transport.requestCount());
        assertEquals(1, capture.messages().stream()
                .filter(message -> message.contains("rejected")).count());

        client.setKey(KEY + "_rotated");
        transport.respond(new HttpTransport.HttpResponse(202, "{}"));
        assertTrue(client.sendEvents(List.of(event())));
        assertEquals(2, transport.requestCount());
        assertFalse(joinWarnings().contains(KEY));
    }

    @Test
    void sendEventsRetries429ThenSucceedsWithExponentialDelays() {
        transport.respond(new HttpTransport.HttpResponse(429, "{}"),
                new HttpTransport.HttpResponse(202, "{}"));
        IngestClient client = client();

        assertTrue(client.sendEvents(List.of(event())));
        assertEquals(2, transport.requestCount());
        assertEquals(List.of(100L), sleeps);
        assertEquals("http_202", client.lastResult());
    }

    @Test
    void sendEventsGivesUpAfterMaxAttemptsOn5xxAndThenBuffers() {
        transport.respond(new HttpTransport.HttpResponse(500, "{}"),
                new HttpTransport.HttpResponse(503, "{}"),
                new HttpTransport.HttpResponse(500, "{}"));
        IngestClient client = client();

        assertFalse(client.sendEvents(List.of(event())));
        assertEquals(3, transport.requestCount());
        assertEquals(List.of(100L, 200L), sleeps);
        assertEquals("http_500", client.lastResult());
        assertTrue(capture.contains("buffered locally"));
    }

    @Test
    void networkFailureIsRetryable() {
        transport.fail(new IOException("timeout"))
                .respond(new HttpTransport.HttpResponse(202, "{}"));
        IngestClient client = client();

        assertTrue(client.sendEvents(List.of(event())));
        assertEquals(2, transport.requestCount());
        assertEquals(List.of(100L), sleeps);
    }

    @Test
    void heartbeatsOn400AreTerminalAndMixedBatchesStayRetryable() {
        transport.respond(new HttpTransport.HttpResponse(400, "{}"));
        IngestClient client = client();
        assertEquals(IngestClient.SendOutcome.PERMANENT,
                client.sendHeartbeatsOutcome(List.of(
                        new HeartbeatSample(3, "2026-01-01T00:00:00Z"))));
        assertTrue(client.isPermanentFailure());

        // A later retryable failure must win over a permanent one so the batch
        // is kept durable rather than dropped.
        config.set("retry.max-attempts", 1);
        transport.respond(new HttpTransport.HttpResponse(400, "{}"),
                new HttpTransport.HttpResponse(503, "{}"));
        IngestClient mixed = client();
        assertEquals(IngestClient.SendOutcome.RETRYABLE,
                mixed.sendHeartbeatsOutcome(List.of(
                        new HeartbeatSample(3, "2026-01-01T00:00:00Z"),
                        new HeartbeatSample(7, "2026-01-01T00:01:00Z"))));
    }

    @Test
    void sendHeartbeatsPostsOneSamplePerRequest() {
        transport.respond(new HttpTransport.HttpResponse(202, "{}"),
                new HttpTransport.HttpResponse(202, "{}"));
        IngestClient client = client();

        assertTrue(client.sendHeartbeats(List.of(
                new HeartbeatSample(3, "2026-01-01T00:00:00Z"),
                new HeartbeatSample(7, "2026-01-01T00:01:00Z"))));
        assertEquals(2, transport.requestCount());
        for (FakeTransport.Request request : transport.requests()) {
            assertEquals("/v1/ingest/heartbeat", request.url().getPath());
            assertEquals(config.getApiKey(), request.headers().get("X-API-Key"));
            JsonObject body = JsonParser.parseString(request.body()).getAsJsonObject();
            assertTrue(body.get("online_count").getAsInt() >= 3);
            assertNotNull(body.get("occurred_at"));
            assertFalse(body.keySet().contains("ip"));
        }
    }

    @Test
    void maskedKeyHelperNeverContainsTheFullKey() {
        String masked = config.getMaskedApiKey();
        assertFalse(masked.contains(KEY));
        assertTrue(masked.startsWith(KEY.substring(0, 4)));
        assertTrue(masked.endsWith("********"));
        assertFalse(joinWarnings().contains(KEY));
    }

    private String joinWarnings() {
        return String.join("\n", capture.messages());
    }
}
