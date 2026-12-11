package com.redstat.plugin.model;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedstatEventTest {

    private static final String OCCURRED_AT = "2026-11-23T12:34:56.789Z";

    @Test
    void jsonUsesExactSpecFieldNamesAndOmitsNullIp() {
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
    void joinWithIpSerializesOptionalIpField() {
        RedstatEvent event = new RedstatEvent(
                "join", "e-ip", "11111111-1111-1111-1111-111111111111",
                "session-1", OCCURRED_AT, "play.example.com", "203.0.113.42",
                Map.of("via", "proxy"));

        JsonObject object = JsonParser.parseString(event.toJson()).getAsJsonObject();

        assertEquals("203.0.113.42", object.get("ip").getAsString());
        assertEquals("proxy", object.getAsJsonObject("metadata").get("via").getAsString());
        assertFalse(event.metadata().isEmpty());
    }

    @Test
    void ipv6AndQuitEventsUseTheIpContract() {
        RedstatEvent ipv6 = new RedstatEvent(
                "join", "e-ip6", "33333333-3333-3333-3333-333333333333",
                "session-6", OCCURRED_AT, null, "2001:db8::1", Map.of());
        assertEquals("2001:db8::1",
                JsonParser.parseString(ipv6.toJson()).getAsJsonObject().get("ip").getAsString());

        RedstatEvent quit = new RedstatEvent(
                "quit", "e-2", "22222222-2222-2222-2222-222222222222",
                "session-2", OCCURRED_AT, null, Map.of());
        JsonObject object = JsonParser.parseString(quit.toJson()).getAsJsonObject();
        assertFalse(object.has("ip"));
        assertTrue(!object.has("domain") || object.get("domain").isJsonNull());

        RedstatEvent forcedQuitIp = new RedstatEvent(
                "quit", "e-4", "22222222-2222-2222-2222-222222222222",
                "session-2", OCCURRED_AT, null, "203.0.113.99", Map.of());
        assertNull(forcedQuitIp.ip());
        assertFalse(JsonParser.parseString(forcedQuitIp.toJson()).getAsJsonObject().has("ip"));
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
    void joinCarriesPlayerNameButQuitNeverDoes() {
        RedstatEvent join = new RedstatEvent(
                "join", "e-name", "11111111-1111-1111-1111-111111111111",
                "session-name", OCCURRED_AT, "play.example.com",
                "203.0.113.42", "  NovaKnight  ");

        JsonObject json = JsonParser.parseString(join.toJson()).getAsJsonObject();
        assertEquals("NovaKnight", json.get("player_name").getAsString());
        assertEquals("NovaKnight", join.playerName());

        RedstatEvent quit = new RedstatEvent(
                "quit", "e-name-q", "11111111-1111-1111-1111-111111111111",
                "session-name", OCCURRED_AT, null, Map.of(), null, "NovaKnight");
        assertNull(quit.playerName());
        assertFalse(JsonParser.parseString(quit.toJson()).getAsJsonObject().has("player_name"));
    }

    @Test
    void blankOrOversizedPlayerNameIsNormalized() {
        RedstatEvent blank = new RedstatEvent(
                "join", "e-blank", "11111111-1111-1111-1111-111111111111",
                "session-blank", OCCURRED_AT, null, Map.of(), null, "   ");
        assertNull(blank.playerName());

        String oversized = "x".repeat(80);
        RedstatEvent longName = new RedstatEvent(
                "join", "e-long", "11111111-1111-1111-1111-111111111111",
                "session-long", OCCURRED_AT, null, Map.of(), null, oversized);
        assertEquals(64, longName.playerName().length());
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
