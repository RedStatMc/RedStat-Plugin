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
    void canonicalIngestJsonUsesOnlyStrictSchemaFieldsAndKeepsSpikeCounts() {
        Map<String, Object> tick = new java.util.LinkedHashMap<>();
        tick.put("tps_1m", 20d);
        tick.put("mspt", 12.5d);
        tick.put("tick_p50_ms", 3.9d);
        tick.put("tick_p95_ms", 8.1d);
        tick.put("tick_p99_ms", 12.5d);
        tick.put("tick_min_ms", 1d);
        tick.put("tick_max_ms", 55d);
        tick.put("spikes", Map.of("spike_50_ms", 3L, "spike_100_ms", 2L,
                "spike_250_ms", 1L));
        // Provider-only extras must never leak into the strict sections.
        tick.put("region_tps", Map.of("world@0,0", 19.5d));
        tick.put("reason", "must_not_leak");

        Map<String, Object> jvm = new java.util.LinkedHashMap<>();
        jvm.put("heap_used_bytes", 536_870_912L);
        jvm.put("heap_max_bytes", 1_073_741_824L);
        jvm.put("non_heap_used_bytes", 52_428_800L);
        jvm.put("process_cpu_load_percent", 125d); // out of schema range: omitted
        jvm.put("system_cpu_load_percent", 30d);
        jvm.put("available", true);

        Map<String, Object> gc = Map.of(
                "collectors", List.of(Map.of("delta_count", 2L, "delta_duration_ms", 10d)),
                "available", true);
        Map<String, Object> player = Map.of("online_count", 5, "max_players", 100,
                "available", true);
        Map<String, Object> availability = Map.of(
                "tick", Map.of("available", true),
                "jvm", Map.of("available", true),
                "world", Map.of("available", false, "reason", "advanced_collection_disabled"));

        PerformanceSample sample = new PerformanceSample("evt-1", "2026-01-01T00:00:00Z",
                Map.of("platform", "paper", "server_id", "srv-1"), tick, jvm, gc,
                Map.of("worlds", List.of(Map.of("name", "world"))),
                Map.of("total_entities", 10), Map.of("worlds", List.of()),
                player, availability);
        JsonObject json = sample.toIngestJson();

        assertEquals(java.util.Set.of("event_id", "occurred_at", "platform", "scope",
                "server_id", "tick", "jvm", "gc", "player", "availability"), json.keySet());
        assertFalse(json.has("timestamp"));
        assertFalse(json.has("server"));
        assertFalse(json.has("world"));
        assertFalse(json.has("entities"));
        assertFalse(json.has("chunks"));

        JsonObject tickJson = json.getAsJsonObject("tick");
        assertEquals(20d, tickJson.get("tps_1m").getAsDouble(), 1e-9);
        assertEquals(12.5d, tickJson.get("mspt_avg").getAsDouble(), 1e-9);
        assertEquals(8.1d, tickJson.get("mspt_p95").getAsDouble(), 1e-9);
        assertEquals(55d, tickJson.get("mspt_max").getAsDouble(), 1e-9);
        assertEquals(3L, tickJson.get("spikes_1m").getAsLong());
        assertEquals(2L, tickJson.get("spikes_5m").getAsLong());
        assertEquals(1L, tickJson.get("spikes_15m").getAsLong());
        assertFalse(tickJson.has("available"));
        assertFalse(tickJson.has("reason"));
        assertFalse(tickJson.has("region_tps"));

        JsonObject jvmJson = json.getAsJsonObject("jvm");
        assertEquals(536.870912d, jvmJson.get("heap_used_mb").getAsDouble(), 1e-9);
        assertEquals(52.4288d, jvmJson.get("nonheap_used_mb").getAsDouble(), 1e-9);
        assertEquals(30d, jvmJson.get("cpu_system_pct").getAsDouble(), 1e-9);
        assertFalse(jvmJson.has("cpu_process_pct"), "out-of-range CPU must be omitted");
        assertFalse(jvmJson.has("available"));

        JsonObject gcJson = json.getAsJsonObject("gc");
        assertEquals(2L, gcJson.get("collections").getAsLong());
        assertEquals(10d, gcJson.get("collection_time_ms").getAsDouble(), 1e-9);

        JsonObject playerJson = json.getAsJsonObject("player");
        assertEquals(5L, playerJson.get("online").getAsLong());
        assertEquals(100L, playerJson.get("max").getAsLong());
        assertFalse(playerJson.has("available"));

        JsonObject availabilityJson = json.getAsJsonObject("availability");
        assertTrue(availabilityJson.get("available").getAsBoolean());
        assertEquals("available", availabilityJson.get("status").getAsString());
        assertFalse(availabilityJson.has("reason"));
    }

    @Test
    void canonicalIngestJsonMarksUnavailableTicksAndOmitsEmptySections() {
        Map<String, Object> tick = Map.of("available", false, "reason", "tick_api_unavailable");
        Map<String, Object> availability = Map.of(
                "tick", tick,
                "jvm", Map.of("available", false, "reason", "jvm_metrics_unavailable"));

        PerformanceSample sample = new PerformanceSample("evt-2", "2026-01-01T00:00:00Z",
                Map.of("platform", "paper"), tick,
                Map.of("available", false, "reason", "jvm_metrics_unavailable"),
                Map.of("available", false, "reason", "no_gc_beans"),
                null, null, null, null, availability);
        JsonObject json = sample.toIngestJson();

        assertFalse(json.has("tick"));
        assertFalse(json.has("jvm"));
        assertFalse(json.has("gc"));
        assertFalse(json.has("player"));
        JsonObject availabilityJson = json.getAsJsonObject("availability");
        assertFalse(availabilityJson.get("available").getAsBoolean());
        assertEquals("unavailable", availabilityJson.get("status").getAsString());
        assertEquals("tick_api_unavailable", availabilityJson.get("reason").getAsString());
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
