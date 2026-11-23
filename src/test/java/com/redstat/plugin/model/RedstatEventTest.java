package com.redstat.plugin.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedstatEventTest {

    private static final String OCCURRED_AT = "2026-11-23T12:34:56.789Z";

    @Test
    void jsonUsesExactSpecFieldNamesAndNeverHasIp() {
        RedstatEvent event = new RedstatEvent(
                "join", "e-1", "11111111-1111-1111-1111-111111111111",
                "session-1", OCCURRED_AT, "play.example.com", Map.of("via", "proxy"));

        String json = event.toJson();
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();

        assertEquals("join", object.get("type").getAsString());
        assertEquals("e-1", object.get("event_id").getAsString());
        assertEquals("11111111-1111-1111-1111-111111111111", object.get("player_uuid").getAsString());
        assertEquals("session-1", object.get("session_id").getAsString());
        assertEquals(OCCURRED_AT, object.get("occurred_at").getAsString());
        assertEquals("play.example.com", object.get("domain").getAsString());
        assertEquals("proxy", object.getAsJsonObject("metadata").get("via").getAsString());

        assertFalse(object.has("ip"));
        assertFalse(object.has("IP"));
        assertFalse(json.contains("\"ip\""));
    }

    @Test
    void nullableDomainIsOmittedOrNull() {
        RedstatEvent event = new RedstatEvent(
                "quit", "e-2", "22222222-2222-2222-2222-222222222222",
                "session-2", OCCURRED_AT, null);

        JsonObject object = JsonParser.parseString(event.toJson()).getAsJsonObject();
        assertTrue(!object.has("domain") || object.get("domain").isJsonNull());
    }

    @Test
    void batchAndHeartbeatUseContractShapes() {
        RedstatEvent event = new RedstatEvent(
                "join", "e-3", "33333333-3333-3333-3333-333333333333",
                "session-3", OCCURRED_AT, null);

        JsonObject batch = JsonParser.parseString(EventBatch.toJson(List.of(event))).getAsJsonObject();
        assertEquals(1, batch.getAsJsonArray("events").size());

        JsonObject heartbeat = JsonParser.parseString(
                new HeartbeatSample(7, OCCURRED_AT).toJson()).getAsJsonObject();
        assertEquals(7, heartbeat.get("online_count").getAsInt());
        assertEquals(OCCURRED_AT, heartbeat.get("occurred_at").getAsString());
        assertFalse(heartbeat.toString().contains("\"ip\""));
    }
}
