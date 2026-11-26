package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable ingest event matching {@code EventIn} from the OpenAPI contract.
 * JSON names are snake_case; nullable fields ({@code domain}, {@code ip}) are
 * omitted by Gson when null. {@code ip} is optional, join-only and captured from
 * the player connection solely for country attribution: it is never logged and
 * never placed in {@code metadata}.
 */
public record RedstatEvent(
        @SerializedName("type") String type,
        @SerializedName("event_id") String eventId,
        @SerializedName("player_uuid") String playerUuid,
        @SerializedName("session_id") String sessionId,
        @SerializedName("occurred_at") String occurredAt,
        @SerializedName("domain") String domain,
        @SerializedName("metadata") Map<String, Object> metadata,
        @SerializedName("ip") String ip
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
        // IP is join-only: even a caller that supplies one on quit never emits it.
        if (!"join".equals(type)) {
            ip = null;
        }
    }

    /** Legacy constructor: an event without an IP (including every quit event). */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain,
                        Map<String, Object> metadata) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, metadata, null);
    }

    /** Legacy constructor: no domain, metadata or IP. */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, Map.of(), null);
    }

    /** Convenience constructor with the IP next to the other optional event fields. */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain,
                        String ip, Map<String, Object> metadata) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, metadata, ip);
    }

    /** Serialize to the exact EventIn JSON field names, omitting null values. */
    public String toJson() {
        return GSON.toJson(this);
    }
}
