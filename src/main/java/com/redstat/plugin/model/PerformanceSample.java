package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One batched performance sample for {@code POST /v1/ingest/performance}.
 *
 * <p>Every field is snake_case, and absent sections are null so Gson omits
 * them entirely. Nested maps also contain only values the platform actually
 * exposed: no guessed TPS, no API key and no player identity or IP.
 */
public record PerformanceSample(
        @SerializedName("event_id") String eventId,
        @SerializedName("timestamp") String timestamp,
        @SerializedName("server") Map<String, Object> server,
        @SerializedName("tick") Map<String, Object> tick,
        @SerializedName("jvm") Map<String, Object> jvm,
        @SerializedName("gc") Map<String, Object> gc,
        @SerializedName("world") Map<String, Object> world,
        @SerializedName("entities") Map<String, Object> entities,
        @SerializedName("chunks") Map<String, Object> chunks,
        @SerializedName("player") Map<String, Object> player,
        @SerializedName("availability") Map<String, Object> availability
) {

    private static final Gson GSON = new Gson();

    public PerformanceSample {
        server = copy(server);
        tick = copy(tick);
        jvm = copy(jvm);
        gc = copy(gc);
        world = copy(world);
        entities = copy(entities);
        chunks = copy(chunks);
        player = copy(player);
        availability = copy(availability);
    }

    /** Serialize with the exact ingest field names, omitting null sections. */
    public String toJson() {
        return GSON.toJson(this);
    }

    /**
     * Canonical {@code POST /v1/ingest/performance} body. Only fields the strict
     * API schema accepts are emitted; provider extras (raw server metadata,
     * {@code available}/{@code reason} flags, nested collector detail) are not
     * sent. No key, IP, host or player identity is ever included.
     */
    public com.google.gson.JsonObject toIngestJson() {
        com.google.gson.JsonObject out = new com.google.gson.JsonObject();
        out.addProperty("event_id", eventId);
        // API expects `occurred_at`, not `timestamp`.
        if (timestamp != null) out.addProperty("occurred_at", timestamp);
        String platform = server != null && server.get("platform") != null
                ? String.valueOf(server.get("platform")) : "unknown";
        out.addProperty("platform", platform);
        out.addProperty("scope", "global");
        if (server != null && server.get("server_id") != null) {
            out.addProperty("server_id", String.valueOf(server.get("server_id")));
        }
        if (tick != null) out.add("tick", canonicalTick(tick));
        if (jvm != null) out.add("jvm", canonicalJvm(jvm));
        if (gc != null) out.add("gc", canonicalGc(gc));
        if (player != null) out.add("player", canonicalPlayer(player));
        out.add("availability", canonicalAvailability());
        return out;
    }

    private static com.google.gson.JsonObject canonicalTick(Map<String, Object> tick) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        copyNumber(tick, o, "tps_1m"); copyNumber(tick, o, "tps_5m"); copyNumber(tick, o, "tps_15m");
        copyNumber(tick, o, "tick_p50_ms", "mspt_p50");
        copyNumber(tick, o, "tick_p95_ms", "mspt_p95");
        copyNumber(tick, o, "tick_p99_ms", "mspt_p99");
        copyNumber(tick, o, "tick_min_ms", "mspt_min");
        copyNumber(tick, o, "tick_max_ms", "mspt_max");
        if (tick.get("mspt") instanceof Number mspt) o.addProperty("mspt_avg", mspt.doubleValue());
        if (tick.get("spikes") instanceof Map<?, ?> spikes) {
            o.addProperty("spikes_1m", intVal(spikes.get("over_50ms")));
            o.addProperty("spikes_5m", intVal(spikes.get("over_100ms")));
            o.addProperty("spikes_15m", intVal(spikes.get("over_250ms")));
        }
        return o;
    }

    private static com.google.gson.JsonObject canonicalJvm(Map<String, Object> jvm) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        if (jvm.get("heap_used_bytes") instanceof Number n) o.addProperty("heap_used_mb", n.doubleValue() / 1_000_000.0d);
        if (jvm.get("heap_max_bytes") instanceof Number n) o.addProperty("heap_max_mb", n.doubleValue() / 1_000_000.0d);
        if (jvm.get("non_heap_used_bytes") instanceof Number n) o.addProperty("nonheap_used_mb", n.doubleValue() / 1_000_000.0d);
        if (jvm.get("process_cpu_load_percent") instanceof Number n) o.addProperty("cpu_process_pct", n.doubleValue());
        if (jvm.get("system_cpu_load_percent") instanceof Number n) o.addProperty("cpu_system_pct", n.doubleValue());
        return o;
    }

    private static com.google.gson.JsonObject canonicalGc(Map<String, Object> gc) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        int collections = 0; double timeMs = 0.0d;
        if (gc.get("collectors") instanceof Iterable<?> collectors) {
            for (Object c : collectors) {
                if (c instanceof Map<?, ?> m) {
                    collections += intVal(m.get("delta_count"));
                    Object d = m.get("delta_duration_ms");
                    if (d instanceof Number n) timeMs += n.doubleValue();
                }
            }
        }
        if (gc.get("collections") instanceof Number n) collections = n.intValue();
        o.addProperty("collections", collections);
        o.addProperty("collection_time_ms", timeMs);
        return o;
    }

    private static com.google.gson.JsonObject canonicalPlayer(Map<String, Object> player) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        Object online = player.get("online_count") != null ? player.get("online_count") : player.get("online");
        Object max = player.get("max_players") != null ? player.get("max_players") : player.get("max");
        if (online instanceof Number n) o.addProperty("online", Math.max(0, n.intValue()));
        if (max instanceof Number n) o.addProperty("max", Math.max(0, n.intValue()));
        return o;
    }

    private com.google.gson.JsonObject canonicalAvailability() {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("available", true);
        o.addProperty("status", "available");
        return o;
    }

    private static void copyNumber(Map<String, Object> src, com.google.gson.JsonObject o, String key) {
        copyNumber(src, o, key, key);
    }

    private static void copyNumber(Map<String, Object> src, com.google.gson.JsonObject o, String key, String dst) {
        if (src.get(key) instanceof Number n) o.addProperty(dst, n.doubleValue());
    }

    private static int intVal(Object value) {
        if (value instanceof Number n) return Math.max(0, n.intValue());
        return 0;
    }

    private static Map<String, Object> copy(Map<String, Object> source) {
        if (source == null) {
            return null;
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
