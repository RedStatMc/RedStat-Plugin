package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ingest contract serialization: exact snake_case names, nullable domain and
 * optional join-only ip, Gson parse-back equality, and a hard guarantee that
 * chat/inventory/address fields are never emitted. IP is only sent in the
 * dedicated {@code ip} field of join events.
 */
class ModelJsonTest {

    private static final String OCCURRED_AT = "2026-11-23T12:34:56.789Z";
    private static final Gson GSON = new Gson();

    private static RedstatEvent join(String id) {
        return new RedstatEvent("join", id, UUID.randomUUID().toString(),
                "session-" + id, OCCURRED_AT, "play.example.com",
                Map.of("via", "proxy"));
    }

    private static void assertNoForbiddenFields(String json) {
        String lower = json.toLowerCase(Locale.ROOT);
        for (String forbidden : List.of("\"chat\"", "\"inventory\"",
                "\"address\"", "\"message\"", "\"item\"")) {
            assertFalse(lower.contains(forbidden), () -> "forbidden field in JSON: " + forbidden);
        }
    }

    @Test
    void eventJsonUsesExactSnakeCaseFieldNames() {
        RedstatEvent event = new RedstatEvent("join", "e-1",
                "11111111-1111-1111-1111-111111111111", "session-1",
                OCCURRED_AT, "play.example.com", Map.of("via", "proxy"));

        String json = event.toJson();
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();

        assertEquals(Set.of("type", "event_id", "player_uuid", "session_id",
                "occurred_at", "domain", "metadata"), object.keySet());
        assertEquals("join", object.get("type").getAsString());
        assertEquals("e-1", object.get("event_id").getAsString());
        assertEquals("11111111-1111-1111-1111-111111111111", object.get("player_uuid").getAsString());
        assertEquals("session-1", object.get("session_id").getAsString());
        assertEquals(OCCURRED_AT, object.get("occurred_at").getAsString());
        assertEquals("play.example.com", object.get("domain").getAsString());
        assertEquals("proxy", object.getAsJsonObject("metadata").get("via").getAsString());
        assertNoForbiddenFields(json);
    }

    @Test
    void nullDomainIsOmittedAndEventRoundTripsThroughGson() {
        RedstatEvent event = new RedstatEvent("quit", "e-2",
                "22222222-2222-2222-2222-222222222222", "session-2",
                OCCURRED_AT, null);

        String json = event.toJson();
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        assertTrue(!object.has("domain") || object.get("domain").isJsonNull());
        assertEquals(event, GSON.fromJson(json, RedstatEvent.class));
        assertNoForbiddenFields(json);
    }

    @Test
    void joinWithIpHasExactFieldsAndRoundTrips() {
        RedstatEvent event = new RedstatEvent("join", "e-ip",
                "11111111-1111-1111-1111-111111111111", "session-ip",
                OCCURRED_AT, "play.example.com", "198.51.100.7", Map.of());

        String json = event.toJson();
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();

        assertEquals(Set.of("type", "event_id", "player_uuid", "session_id",
                "occurred_at", "domain", "metadata", "ip"), object.keySet());
        assertEquals("198.51.100.7", object.get("ip").getAsString());
        assertEquals(event, GSON.fromJson(json, RedstatEvent.class));
        assertNoForbiddenFields(json);
    }

    @Test
    void quitNeverHasAnIpFieldEvenWhenConstructedWithNull() {
        RedstatEvent quit = new RedstatEvent("quit", "e-q",
                "22222222-2222-2222-2222-222222222222", "session-q",
                OCCURRED_AT, null, Map.of(), null);

        JsonObject object = JsonParser.parseString(quit.toJson()).getAsJsonObject();
        assertFalse(object.has("ip"));
        assertEquals(quit, GSON.fromJson(quit.toJson(), RedstatEvent.class));
    }

    @Test
    void eventWithMetadataRoundTripsThroughGson() {
        RedstatEvent event = join("e-3");

        String json = event.toJson();

        assertEquals(event, GSON.fromJson(json, RedstatEvent.class));
        assertNoForbiddenFields(json);
    }

    @Test
    void batchJsonHasOnlyEventsAndRoundTrips() {
        List<RedstatEvent> events = List.of(join("b-1"), join("b-2"));
        EventBatch batch = new EventBatch(events);

        String json = batch.toJson();
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();

        assertEquals(Set.of("events"), object.keySet());
        assertEquals(2, object.getAsJsonArray("events").size());
        assertEquals(EventBatch.toJson(events), json);
        assertEquals(batch, GSON.fromJson(json, EventBatch.class));
        assertNoForbiddenFields(json);
    }

    @Test
    void heartbeatJsonHasExactFieldsAndRoundTrips() {
        HeartbeatSample sample = new HeartbeatSample(7, OCCURRED_AT);

        String json = sample.toJson();
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();

        assertEquals(Set.of("online_count", "occurred_at"), object.keySet());
        assertEquals(7, object.get("online_count").getAsInt());
        assertEquals(OCCURRED_AT, object.get("occurred_at").getAsString());
        assertEquals(sample, GSON.fromJson(json, HeartbeatSample.class));
        assertNoForbiddenFields(json);
    }

    @Test
    void heartbeatRejectsInvalidValues() {
        assertThrows(IllegalArgumentException.class, () -> new HeartbeatSample(-1, OCCURRED_AT));
        assertThrows(NullPointerException.class, () -> new HeartbeatSample(1, null));
    }
}
