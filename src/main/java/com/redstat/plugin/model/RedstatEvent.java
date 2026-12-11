package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable ingest event matching {@code EventIn} from the OpenAPI contract.
 * JSON names are snake_case; nullable fields ({@code domain}, {@code ip},
 * {@code player_name}) are omitted by Gson when null. {@code ip} is optional,
 * join-only and captured from the player connection solely for country
 * attribution: it is never logged and never placed in {@code metadata}.
 * {@code player_name} is also join-only and is the player's current in-game
 * name, so the dashboard can label a UUID without an external lookup.
 */
public record RedstatEvent(
        @SerializedName("type") String type,
        @SerializedName("event_id") String eventId,
        @SerializedName("player_uuid") String playerUuid,
        @SerializedName("session_id") String sessionId,
        @SerializedName("occurred_at") String occurredAt,
        @SerializedName("domain") String domain,
        @SerializedName("metadata") Map<String, Object> metadata,
        @SerializedName("ip") String ip,
        @SerializedName("player_name") String playerName
) {

    private static final Gson GSON = new Gson();
    private static final int MAX_PLAYER_NAME_LENGTH = 64;

    public RedstatEvent {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(playerUuid, "playerUuid");
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        metadata = metadata == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
        // IP and player name are join-only: even a caller that supplies them on
        // quit never emits them.
        if (!"join".equals(type)) {
            ip = null;
            playerName = null;
        } else if (playerName != null) {
            playerName = playerName.trim();
            if (playerName.isEmpty()) {
                playerName = null;
            } else if (playerName.length() > MAX_PLAYER_NAME_LENGTH) {
                playerName = playerName.substring(0, MAX_PLAYER_NAME_LENGTH);
            }
        }
    }

    /** Legacy constructor: an event without an IP or player name. */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain,
                        Map<String, Object> metadata) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, metadata, null, null);
    }

    /** Legacy constructor: no domain, metadata, IP or player name. */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, Map.of(), null, null);
    }

    /** Convenience constructor with the IP next to the other optional event fields. */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain,
                        String ip, Map<String, Object> metadata) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, metadata, ip, null);
    }

    /** Compatibility constructor matching the previous metadata-then-IP order. */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain,
                        Map<String, Object> metadata, String ip) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, metadata, ip, null);
    }

    /** Join convenience constructor with a server-captured player name. */
    public RedstatEvent(String type, String eventId, String playerUuid,
                        String sessionId, String occurredAt, String domain,
                        String ip, String playerName) {
        this(type, eventId, playerUuid, sessionId, occurredAt, domain, Map.of(), ip, playerName);
    }

    /** Serialize to the exact EventIn JSON field names, omitting null values. */
    public String toJson() {
        return GSON.toJson(this);
    }
}
