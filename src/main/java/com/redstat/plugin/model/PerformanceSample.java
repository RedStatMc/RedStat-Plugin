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

    private static Map<String, Object> copy(Map<String, Object> source) {
        if (source == null) {
            return null;
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
