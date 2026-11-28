package com.redstat.plugin.performance;

import com.redstat.plugin.model.PerformanceSample;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Combines tick samples, platform readings and optional collector sections
 * into one payload. This class performs no I/O and no scheduling: the
 * {@link PerformanceScheduler} owns both.
 */
public final class PerformanceAggregator {

    /** Latest section snapshots supplied by the dedicated timers. */
    public record Parts(
            Map<String, Object> jvm,
            Map<String, Object> gc,
            Map<String, Object> world,
            Map<String, Object> entities,
            Map<String, Object> chunks
    ) {
        public static final Parts EMPTY = new Parts(null, null, null, null, null);
    }

    private final TickSampler sampler;
    private final PerformanceProvider provider;
    private final JvmMetricsCollector jvm;
    private final GcMetricsCollector gc;
    private final WorldMetricsCollector world;
    private final EntityMetricsCollector entities;
    private final ChunkMetricsCollector chunks;
    private final PerformancePayloadBuilder builder;

    public PerformanceAggregator(TickSampler sampler, PerformanceProvider provider,
                                 JvmMetricsCollector jvm, GcMetricsCollector gc,
                                 WorldMetricsCollector world, EntityMetricsCollector entities,
                                 ChunkMetricsCollector chunks, PerformancePayloadBuilder builder) {
        this.sampler = sampler;
        this.provider = provider;
        this.jvm = jvm;
        this.gc = gc;
        this.world = world;
        this.entities = entities;
        this.chunks = chunks;
        this.builder = builder == null ? new PerformancePayloadBuilder() : builder;
    }

    /** Builds one complete sample from the latest collector snapshots. */
    public PerformanceSample collect(Parts parts) {
        Parts effective = parts == null ? Parts.EMPTY : parts;
        TickReading reading = provider.read();

        Map<String, Object> tick = tickSection(reading);
        Map<String, Object> server = new LinkedHashMap<>(builder.serverSnapshot());
        server.put("platform", provider.platform());

        Map<String, Object> player = playerSection(server);
        Map<String, Object> availability = new LinkedHashMap<>();
        availability.put("tick", Availability.status(tick));
        availability.put("region_tps", reading.regionTps().isEmpty()
                ? Availability.unavailable("region_tps_unavailable") : Availability.available());
        availability.put("jvm", Availability.status(effective.jvm()));
        availability.put("gc", Availability.status(effective.gc()));
        availability.put("world", Availability.status(effective.world()));
        availability.put("entities", Availability.status(effective.entities()));
        availability.put("chunks", Availability.status(effective.chunks()));
        availability.put("player", Availability.status(player));

        return builder.build(new PerformancePayloadBuilder.SampleParts(
                null, null, server, tick, effective.jvm(), effective.gc(), effective.world(),
                effective.entities(), effective.chunks(), player, availability));
    }

    /** Converts one provider reading plus local sampler statistics to JSON keys. */
    public Map<String, Object> tickSection(TickReading reading) {
        TickReading value = reading == null ? TickReading.unavailable("tick_api_unavailable") : reading;
        Map<String, Object> tick = new LinkedHashMap<>();
        putIfPresent(tick, "tps_1m", value.tpsOneMinute());
        putIfPresent(tick, "tps_5m", value.tpsFiveMinutes());
        putIfPresent(tick, "tps_15m", value.tpsFifteenMinutes());
        putIfPresent(tick, "mspt", value.averageTickTimeMs());
        putIfPresent(tick, "tick_p50_ms", sampler.p50());
        putIfPresent(tick, "tick_p95_ms", sampler.p95());
        putIfPresent(tick, "tick_p99_ms", sampler.p99());
        putIfPresent(tick, "tick_min_ms", sampler.min());
        putIfPresent(tick, "tick_max_ms", sampler.max());
        tick.put("tick_samples", sampler.size());
        tick.put("spikes", sampler.spikes());
        if (!value.regionTps().isEmpty()) {
            tick.put("region_tps", value.regionTps());
        }
        boolean available = value.available() || sampler.size() > 0;
        tick.put("available", available);
        if (!available) {
            tick.put("reason", value.unavailableReason() == null
                    ? "tick_api_unavailable" : value.unavailableReason());
        }
        return tick;
    }

    /** Online count only: no UUID, name, address or session data. */
    private static Map<String, Object> playerSection(Map<String, Object> server) {
        Map<String, Object> player = new LinkedHashMap<>();
        Object online = server.get("online_players");
        if (online instanceof Number number) {
            int count = Math.max(0, number.intValue());
            player.put("online_count", count);
        }
        Object max = server.get("max_players");
        if (max instanceof Number number) {
            player.put("max_players", Math.max(0, number.intValue()));
        }
        if (player.isEmpty()) {
            return Availability.unavailable("player_count_unavailable");
        }
        player.put("available", true);
        return player;
    }

    /** Feeds tick times into the local ring buffer; safe on any timer thread. */
    public void sampleTickTimes(TickReading reading) {
        if (reading != null) {
            sampler.addMillis(reading.tickTimesMs());
        }
    }

    public TickSampler sampler() {
        return sampler;
    }

    public PerformanceProvider provider() {
        return provider;
    }

    public Map<String, Object> collectJvm() {
        return jvm.collect();
    }

    public Map<String, Object> collectGc() {
        return gc.collect();
    }

    public Map<String, Object> collectWorld() {
        return world.collect();
    }

    public Map<String, Object> collectEntities() {
        return entities.collect();
    }

    public Map<String, Object> collectChunks() {
        return chunks.collect();
    }

    private static void putIfPresent(Map<String, Object> map, String key, Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }
}
