package com.redstat.plugin.capture;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** EventQueue is shared infrastructure; this verifies the capture hand-off shape. */
class EventQueueTest {

    private static RedstatEvent event(String eventId, String domain) {
        return new RedstatEvent("join", eventId, UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), "2026-11-23T12:34:56.789Z", domain, Map.of());
    }

    @Test
    void offeredEventHasExactContractFieldsAndNoIp() {
        EventQueue queue = new EventQueue(4);
        assertTrue(queue.offer(event("event-1", "vote-site.example.com")));

        RedstatEvent stored = queue.drain(1).get(0);
        JsonObject json = JsonParser.parseString(stored.toJson()).getAsJsonObject();
        assertEquals(Set.of("type", "event_id", "player_uuid", "session_id",
                "occurred_at", "domain", "metadata"), json.keySet());
        assertEquals("join", json.get("type").getAsString());
        assertEquals("event-1", json.get("event_id").getAsString());
        assertEquals("vote-site.example.com", json.get("domain").getAsString());
        assertTrue(json.get("metadata").getAsJsonObject().isEmpty());
        assertFalse(json.keySet().stream().anyMatch(k -> k.equalsIgnoreCase("ip")));
    }

    @Test
    void fullQueueCountsDropsAndKeepsFifoOrder() {
        // Fresh bounded queue, never the 10k singleton.
        EventQueue queue = new EventQueue(1);
        assertTrue(queue.offer(event("first", null)));
        assertFalse(queue.offer(event("second", null)));
        assertEquals(1, queue.droppedCount());
        assertEquals(1, queue.size());

        assertEquals("first", queue.drain(10).get(0).eventId());
        assertTrue(queue.drain(10).isEmpty());
    }

    @Test
    void nullDomainIsOmittedFromJson() {
        JsonObject json = JsonParser.parseString(event("e", null).toJson()).getAsJsonObject();
        assertFalse(json.has("domain"));
        assertFalse(json.toString().contains("ip"));
    }
}
