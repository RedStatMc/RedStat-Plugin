package com.redstat.plugin.performance;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.ingest.HttpTransport;
import com.redstat.plugin.ingest.IngestClient;
import com.redstat.plugin.ingest.RetryPolicy;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.PerformanceSample;
import com.redstat.plugin.testutil.PluginFakes;
import com.redstat.plugin.testutil.WarningCapture;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayloadTest {

    @TempDir
    Path tempDir;

    @Test
    void payloadModelUsesSnakeCaseAndOmitsUnavailableSections() {
        PerformancePayloadBuilder builder = new PerformancePayloadBuilder(
                () -> Map.of("online_players", 4, "version", "test"),
                () -> "event-1", () -> "2026-01-01T00:00:00Z");

        PerformanceSample sample = builder.build(new PerformancePayloadBuilder.SampleParts(
                null, null, Map.of("platform", "paper"), Map.of("tps_1m", 20d),
                null, Map.of("available", false, "reason", "no_gc_beans"),
                null, null, null, null, Map.of("tick", Map.of("available", true))));

        JsonObject json = JsonParser.parseString(sample.toJson()).getAsJsonObject();
        assertEquals("event-1", json.get("event_id").getAsString());
        assertEquals("2026-01-01T00:00:00Z", json.get("timestamp").getAsString());
        // Bukkit is unavailable in unit tests, so the builder must omit rather
        // than invent player counts; the server section still exists.
        assertTrue(json.has("server"));
        assertEquals(20d, json.get("tick").getAsJsonObject().get("tps_1m").getAsDouble(), 1e-9);
        assertEquals("no_gc_beans", json.get("gc").getAsJsonObject().get("reason").getAsString());
        assertFalse(json.has("jvm"));
        assertFalse(json.has("world"));
        assertFalse(json.has("entities"));
        assertFalse(json.has("chunks"));
        assertFalse(json.has("player"));
        String raw = sample.toJson();
        assertFalse(raw.contains("api.key"), "keys must never enter payloads");
        assertFalse(raw.contains("\"ip\""), "IPs must never enter performance payloads");
    }

    @Test
    void aggregatorCombinesTickProviderSamplerAndAvailability() {
        TickSampler sampler = new TickSampler();
        sampler.addMillis(new double[]{10d, 20d, 30d});
        PaperPerformanceProvider provider = new PaperPerformanceProvider(() ->
                new PaperPerformanceProvider.RawTicks(
                        new double[]{20d, 19d, 18d}, new long[]{50_000_000L}, 12.5d));
        Supplier<Collection<World>> forbidden = () -> {
            throw new AssertionError("disabled collectors must not read worlds");
        };
        PerformancePayloadBuilder builder = new PerformancePayloadBuilder(
                () -> Map.of("online_players", 3), () -> "event-2", () -> "2026-01-01T00:00:00Z");
        PerformanceAggregator aggregator = new PerformanceAggregator(
                sampler, provider,
                new JvmMetricsCollector(null, List.of(), null, null),
                new GcMetricsCollector(List.of()),
                new WorldMetricsCollector(false, false, forbidden, null),
                new EntityMetricsCollector(false, false, false, forbidden, null),
                new ChunkMetricsCollector(false, false, false, forbidden, null),
                builder);

        PerformanceSample sample = aggregator.collect(PerformanceAggregator.Parts.EMPTY);
        JsonObject json = JsonParser.parseString(sample.toJson()).getAsJsonObject();
        JsonObject tick = json.get("tick").getAsJsonObject();
        assertEquals(20d, tick.get("tps_1m").getAsDouble(), 1e-9);
        assertEquals(12.5d, tick.get("mspt").getAsDouble(), 1e-9);
        assertEquals(20d, tick.get("tick_p50_ms").getAsDouble(), 1e-9);
        assertEquals(30d, tick.get("tick_p99_ms").getAsDouble(), 1e-9);
        assertEquals(3, tick.get("tick_samples").getAsInt());
        assertTrue(tick.get("available").getAsBoolean());
        assertFalse(tick.has("region_tps"), "Paper has no region TPS");
        JsonObject availability = json.get("availability").getAsJsonObject();
        assertTrue(availability.get("tick").getAsJsonObject().get("available").getAsBoolean());
        assertFalse(availability.get("region_tps").getAsJsonObject().get("available").getAsBoolean());
        assertFalse(availability.get("world").getAsJsonObject().get("available").getAsBoolean());
        assertEquals(3, json.get("player").getAsJsonObject().get("online_count").getAsInt());
        assertEquals("paper", json.get("server").getAsJsonObject().get("platform").getAsString());
    }

    @Test
    void performanceConfigHasDocumentedDefaultsAndTypedGetters() {
        ConfigManager config = new ConfigManager(PluginFakes.plugin(
                new YamlConfiguration(), tempDir, null));
        config.load();

        assertTrue(config.isPerformanceEnabled());
        assertEquals(15L, config.getPerformanceIntervalSummarySeconds());
        assertEquals(15L, config.getPerformanceIntervalJvmSeconds());
        assertEquals(30L, config.getPerformanceIntervalGcSeconds());
        assertEquals(60L, config.getPerformanceIntervalWorldSeconds());
        assertEquals(60L, config.getPerformanceIntervalChunkSeconds());
        assertFalse(config.isPerformanceAdvancedEnabled());
        assertTrue(config.isPerformanceEntitiesEnabled());
        assertTrue(config.isPerformanceChunksEnabled());

        config.set("performance.enabled", false);
        config.set("performance.advanced.enabled", true);
        assertFalse(config.isPerformanceEnabled());
        assertTrue(config.isPerformanceAdvancedEnabled());
    }

    @Test
    void genericPostReusesIngestTransportWithoutDuplicateHttpLogic() {
        RecordingTransport transport = new RecordingTransport();
        WarningCapture capture = new WarningCapture();
        WarningLogger warnings = capture.warnings();
        IngestClient client = new IngestClient("https://api.test/", "sk_test", transport,
                new RetryPolicy(1, 0L), warnings);
        PerformanceSample sample = new PerformanceSample("event-3", "2026-01-01T00:00:00Z",
                null, null, null, null, null, null, null, null, null);

        assertEquals(IngestClient.SendOutcome.OK, client.sendPerformance(List.of(sample)));

        assertEquals("/v1/ingest/performance", transport.path);
        assertEquals("POST", transport.method);
        assertEquals("sk_test", transport.headers.get("X-API-Key"));
        assertNotNull(transport.body);
        assertTrue(transport.body.contains("\"samples\""));
        assertTrue(transport.body.contains("event-3"));
        assertFalse(transport.body.contains("sk_test"), "the key must never be in the body");
        assertTrue(capture.messages().isEmpty());
    }

    private static final class RecordingTransport implements HttpTransport {
        private String method;
        private String path;
        private String body;
        private Map<String, String> headers = Map.of();

        @Override
        public HttpResponse send(String method, URI url, Map<String, String> headers, String body)
                throws IOException {
            this.method = method;
            this.path = url.getPath();
            this.headers = headers;
            this.body = body;
            return new HttpResponse(202, "{}");
        }
    }
}
