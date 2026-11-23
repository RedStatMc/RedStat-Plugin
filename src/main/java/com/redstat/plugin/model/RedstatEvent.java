package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable ingest event matching {@code EventIn} from the OpenAPI contract.
 * JSON names are snake_case; {@code domain} is nullable and omitted by Gson
 * when null. There is intentionally no IP field of any kind.
 */
public record RedstatEvent(
        @SerializedName("type") String type,
        @SerializedName("event_id") String eventId,
        @SerializedName("player_uuid") String playerUuid,
        @SerializedName("session_id") String sessionId,
        @SerializedName("occurred_at") String occurredAt,
        @SerializedName("domain") String domain,
        @SerializedName("metadata") Map<String, Object> metadata
) {

    private static final Gson GSON = new Gson();

    public RedstatEvent {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(playerUuid, "playerUuid");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        metadata = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, Map.of());
    }

    /** Serialize to the exact EventIn JSON field names. */
    public String toJson() {
        return GSON.toJson(this);
    }
}
