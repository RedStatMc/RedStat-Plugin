package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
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

    // Bounds mirror the strict ingest schema; out-of-range values are omitted
    // rather than clamped, so the API never stores a guessed metric.
    private static final double MAX_TPS = 100_000d;
    private static final double MAX_MSPT = 1_000_000d;
    private static final double MAX_MB = 1_000_000_000d;
    private static final long MAX_COUNT = 1_000_000_000_000L;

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
    public JsonObject toIngestJson() {
        JsonObject out = new JsonObject();
        if (eventId != null && !eventId.isBlank()) {
            out.addProperty("event_id", clip(eventId, 128));
        }
        // API expects `occurred_at`, not `timestamp`.
        if (timestamp != null && !timestamp.isBlank()) {
            out.addProperty("occurred_at", timestamp);
        }
        String platform = server == null ? null : text(server.get("platform"));
        if (platform == null || platform.isBlank()) {
            platform = "unknown";
        }
        out.addProperty("platform", clip(platform, 32));
        out.addProperty("scope", "global");
        String serverId = server == null ? null : text(server.get("server_id"));
        if (serverId != null && !serverId.isBlank() && serverId.length() <= 36) {
            out.addProperty("server_id", serverId);
        }
        if (tick != null) {
            JsonObject canonical = canonicalTick(tick);
            if (canonical.size() > 0) {
                out.add("tick", canonical);
            }
        }
        if (jvm != null) {
            JsonObject canonical = canonicalJvm(jvm);
            if (canonical.size() > 0) {
                out.add("jvm", canonical);
            }
        }
        if (gc != null) {
            JsonObject canonical = canonicalGc(gc);
            if (canonical.size() > 0) {
                out.add("gc", canonical);
            }
        }
        if (player != null) {
            JsonObject canonical = canonicalPlayer(player);
            if (canonical.size() > 0) {
                out.add("player", canonical);
            }
        }
        out.add("availability", canonicalAvailability(availability));
        return out;
    }

    private static JsonObject canonicalTick(Map<String, Object> tick) {
        JsonObject o = new JsonObject();
        if (!sectionUsable(tick)) {
            return o;
        }
        copyNumber(tick, o, "tps_1m", "tps_1m", 0d, MAX_TPS);
        copyNumber(tick, o, "tps_5m", "tps_5m", 0d, MAX_TPS);
        copyNumber(tick, o, "tps_15m", "tps_15m", 0d, MAX_TPS);
        copyNumber(tick, o, "tick_p50_ms", "mspt_p50", 0d, MAX_MSPT);
        copyNumber(tick, o, "tick_p95_ms", "mspt_p95", 0d, MAX_MSPT);
        copyNumber(tick, o, "tick_p99_ms", "mspt_p99", 0d, MAX_MSPT);
        copyNumber(tick, o, "tick_min_ms", "mspt_min", 0d, MAX_MSPT);
        copyNumber(tick, o, "tick_max_ms", "mspt_max", 0d, MAX_MSPT);
        if (tick.get("mspt") instanceof Number mspt) {
            addBounded(o, "mspt_avg", mspt.doubleValue(), 0d, MAX_MSPT);
        }
        // The local sampler keeps cumulative severity counters. The strict API
        // names the three buckets spikes_1m/5m/15m; only those canonical keys
        // (and not the local "available"/"reason"/"region_tps" extras) are sent.
        Long one = count(tick.get("spikes_1m"));
        Long five = count(tick.get("spikes_5m"));
        Long fifteen = count(tick.get("spikes_15m"));
        if (tick.get("spikes") instanceof Map<?, ?> spikes) {
            one = firstNonNull(one, count(spikes.get("spike_50_ms")), count(spikes.get("over_50ms")));
            five = firstNonNull(five, count(spikes.get("spike_100_ms")), count(spikes.get("over_100ms")));
            fifteen = firstNonNull(fifteen, count(spikes.get("spike_250_ms")),
                    count(spikes.get("over_250ms")));
        }
        if (one != null) o.addProperty("spikes_1m", one);
        if (five != null) o.addProperty("spikes_5m", five);
        if (fifteen != null) o.addProperty("spikes_15m", fifteen);
        return o;
    }

    private static JsonObject canonicalJvm(Map<String, Object> jvm) {
        JsonObject o = new JsonObject();
        if (!sectionUsable(jvm)) {
            return o;
        }
        if (jvm.get("heap_used_bytes") instanceof Number n) {
            addBounded(o, "heap_used_mb", n.doubleValue() / 1_000_000.0d, 0d, MAX_MB);
        }
        if (jvm.get("heap_max_bytes") instanceof Number n) {
            addBounded(o, "heap_max_mb", n.doubleValue() / 1_000_000.0d, 0d, MAX_MB);
        }
        if (jvm.get("non_heap_used_bytes") instanceof Number n) {
            addBounded(o, "nonheap_used_mb", n.doubleValue() / 1_000_000.0d, 0d, MAX_MB);
        }
        if (jvm.get("process_cpu_load_percent") instanceof Number n) {
            addBounded(o, "cpu_process_pct", n.doubleValue(), 0d, 100d);
        }
        if (jvm.get("system_cpu_load_percent") instanceof Number n) {
            addBounded(o, "cpu_system_pct", n.doubleValue(), 0d, 100d);
        }
        return o;
    }

    private static JsonObject canonicalGc(Map<String, Object> gc) {
        JsonObject o = new JsonObject();
        if (!sectionUsable(gc)) {
            return o;
        }
        long collections = 0L;
        double timeMs = 0.0d;
        if (gc.get("collectors") instanceof Iterable<?> collectors) {
            for (Object c : collectors) {
                if (c instanceof Map<?, ?> m) {
                    Long delta = count(m.get("delta_count"));
                    if (delta != null) {
                        collections += delta;
                    }
                    if (m.get("delta_duration_ms") instanceof Number n
                            && Double.isFinite(n.doubleValue()) && n.doubleValue() >= 0d) {
                        timeMs += n.doubleValue();
                    }
                }
            }
        }
        if (gc.get("collections") instanceof Number n) {
            collections = Math.max(0L, Math.min(MAX_COUNT, n.longValue()));
        }
        if (gc.get("collection_time_ms") instanceof Number n
                && Double.isFinite(n.doubleValue()) && n.doubleValue() >= 0d) {
            timeMs = n.doubleValue();
        }
        o.addProperty("collections", Math.min(MAX_COUNT, collections));
        o.addProperty("collection_time_ms", Math.min(MAX_MSPT, timeMs));
        return o;
    }

    private static JsonObject canonicalPlayer(Map<String, Object> player) {
        JsonObject o = new JsonObject();
        if (!sectionUsable(player)) {
            return o;
        }
        Object online = player.get("online_count") != null ? player.get("online_count") : player.get("online");
        Object max = player.get("max_players") != null ? player.get("max_players") : player.get("max");
        Long onlineCount = count(online);
        Long maxCount = count(max);
        if (onlineCount != null) o.addProperty("online", onlineCount);
        if (maxCount != null) o.addProperty("max", maxCount);
        return o;
    }

    /**
     * Flattens the internal per-section availability map to the single strict
     * schema object. Missing data is never reported as healthy: an unavailable
     * tick reading marks the whole sample unavailable. Optional sections that
     * are disabled by configuration do not make the sample unhealthy. Direct
     * canonical maps pass through.
     */
    private static JsonObject canonicalAvailability(Map<String, Object> availability) {
        JsonObject o = new JsonObject();
        if (availability == null || availability.isEmpty()) {
            o.addProperty("available", true);
            o.addProperty("status", "available");
            return o;
        }
        if (availability.get("available") instanceof Boolean direct) {
            o.addProperty("available", direct);
            // Keep the status consistent with the boolean instead of trusting a
            // mismatched value supplied by an older payload.
            o.addProperty("status", direct ? "available" : "unavailable");
            String reason = text(availability.get("reason"));
            if (reason != null && !reason.isBlank()) {
                o.addProperty("reason", clip(reason, 255));
            }
            return o;
        }

        boolean anySection = false;
        boolean anyAvailable = false;
        boolean tickSeen = false;
        boolean tickAvailable = false;
        String tickReason = null;
        String firstReason = null;
        // Map iteration order is unspecified: derive the reported reason
        // deterministically, with the tick section taking priority.
        for (Map.Entry<String, Object> entry : availability.entrySet()) {
            if (!(entry.getValue() instanceof Map<?, ?> section)) {
                continue;
            }
            anySection = true;
            boolean ok = Boolean.TRUE.equals(section.get("available"));
            if ("tick".equals(entry.getKey())) {
                tickSeen = true;
                tickAvailable = ok;
                tickReason = text(section.get("reason"));
            }
            if (ok) {
                anyAvailable = true;
            } else if (firstReason == null) {
                firstReason = text(section.get("reason"));
            }
        }
        boolean available = tickSeen ? tickAvailable : (!anySection || anyAvailable);
        o.addProperty("available", available);
        o.addProperty("status", available ? "available" : "unavailable");
        String reason = tickSeen && !tickAvailable ? tickReason : firstReason;
        if (!available && reason != null && !reason.isBlank()) {
            o.addProperty("reason", clip(reason, 255));
        }
        return o;
    }

    private static boolean sectionUsable(Map<String, Object> section) {
        return section != null && !section.isEmpty()
                && !Boolean.FALSE.equals(section.get("available"));
    }

    private static void copyNumber(Map<String, Object> src, JsonObject o, String key,
                                   String dst, double min, double max) {
        if (src.get(key) instanceof Number n) {
            addBounded(o, dst, n.doubleValue(), min, max);
        }
    }

    private static void addBounded(JsonObject o, String key, double value, double min, double max) {
        if (Double.isFinite(value) && value >= min && value <= max) {
            o.addProperty(key, value);
        }
    }

    private static Long count(Object value) {
        if (!(value instanceof Number n)) {
            return null;
        }
        long parsed = n.longValue();
        return parsed < 0L || parsed > MAX_COUNT ? null : parsed;
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... values) {
        if (values != null) {
            for (T value : values) {
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String clip(String value, int maxLength) {
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private static Map<String, Object> copy(Map<String, Object> source) {
        if (source == null) {
            return null;
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
