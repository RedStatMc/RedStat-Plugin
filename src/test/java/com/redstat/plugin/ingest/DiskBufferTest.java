package com.redstat.plugin.ingest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.testutil.WarningCapture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiskBufferTest {

    @TempDir
    Path tempDir;

    private Path file;
    private WarningCapture capture;

    @BeforeEach
    void setUp() {
        EventQueue.instance().clear();
        file = tempDir.resolve("buffer").resolve("events.jsonl");
        capture = new WarningCapture();
    }

    @AfterEach
    void tearDown() {
        EventQueue.instance().clear();
    }

    private static RedstatEvent event(String id) {
        return new RedstatEvent("join", id, "00000000-0000-0000-0000-000000000001",
                "session-" + id, "2026-01-01T00:00:00Z", "hub.example.test",
                Map.of("pad", "x".repeat(80)));
    }

    @Test
    void appendWritesJsonlWithExactEventFields() throws IOException {
        DiskBuffer buffer = new DiskBuffer(file, 1024L * 1024L, capture.warnings());
        assertTrue(buffer.append(event("evt-0001")));

        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(1, lines.size());
        JsonObject json = JsonParser.parseString(lines.get(0)).getAsJsonObject();
        assertEquals("evt-0001", json.get("event_id").getAsString());
        assertEquals("join", json.get("type").getAsString());
        assertFalse(json.keySet().contains("ip"));
        assertEquals(1, buffer.size());
        assertTrue(buffer.byteSize() > 0);
    }

    @Test
    void capDropsOldestLinesIncrementsCounterAndWarnsOnce() throws IOException {
        RedstatEvent first = event("evt-0001");
        RedstatEvent second = event("evt-0002");
        RedstatEvent third = event("evt-0003");
        int lineBytes = first.toJson().getBytes(StandardCharsets.UTF_8).length + 1;
        DiskBuffer buffer = new DiskBuffer(file, lineBytes * 2L, capture.warnings());

        assertTrue(buffer.appendAll(List.of(first, second, third)));
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("evt-0002"), "oldest line must be dropped first");
        assertTrue(lines.get(1).contains("evt-0003"));
        assertEquals(1, buffer.droppedCount());
        assertEquals(2, buffer.size());
        assertEquals(1, capture.messages().stream()
                .filter(message -> message.contains("dropped")).count());
    }

    @Test
    void reloadSkipsMalformedLinesOnceAndPreservesEventId() throws IOException {
        DiskBuffer buffer = new DiskBuffer(file, 1024L * 1024L, capture.warnings());
        String valid = event("evt-0042").toJson();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "not json\n" + valid + "\n{\"type\":\"join\"}\n", StandardCharsets.UTF_8);

        buffer.reload();
        assertEquals(2, buffer.malformedSkipped());
        assertEquals(1, EventQueue.instance().size());
        assertEquals("evt-0042", EventQueue.instance().drain(1).get(0).eventId());
        assertEquals(0L, Files.size(file));
        assertEquals(1, capture.messages().stream()
                .filter(message -> message.contains("malformed")).count());
    }

    @Test
    void bufferedJoinKeepsIpAndPlayerNameWhileQuitKeepsNeither() throws IOException {
        DiskBuffer writer = new DiskBuffer(file, 1024L * 1024L, capture.warnings());
        RedstatEvent join = new RedstatEvent("join", "ip-join",
                "00000000-0000-0000-0000-000000000001", "session-ip",
                "2026-01-01T00:00:00Z", "hub.example.test", "203.0.113.9", "NovaKnight");
        RedstatEvent quit = new RedstatEvent("quit", "ip-quit",
                "00000000-0000-0000-0000-000000000001", "session-ip",
                "2026-01-01T00:01:00Z", null, Map.of(), null, "NovaKnight");
        assertTrue(writer.appendAll(List.of(join, quit)));

        // A hand-edited quit with an IP/name must be stripped on the way back in.
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        Files.writeString(file, raw.replace("\"type\":\"quit\"",
                        "\"type\":\"quit\",\"ip\":\"203.0.113.9\",\"player_name\":\"NovaKnight\""),
                StandardCharsets.UTF_8);

        DiskBuffer reader = new DiskBuffer(file, 1024L * 1024L, capture.warnings());
        reader.reload();

        List<RedstatEvent> requeued = EventQueue.instance().drain(10);
        assertEquals(2, requeued.size());
        assertEquals("203.0.113.9", requeued.get(0).ip());
        assertEquals("NovaKnight", requeued.get(0).playerName());
        assertNull(requeued.get(1).ip());
        assertNull(requeued.get(1).playerName());
        assertTrue(capture.messages().stream().noneMatch(message -> message.contains("203.0.113.9")));
    }

    @Test
    void reloadRequeuesBufferedEventsWithTheirOriginalIds() throws IOException {
        DiskBuffer writer = new DiskBuffer(file, 1024L * 1024L, capture.warnings());
        writer.appendAll(List.of(event("evt-0100"), event("evt-0101")));

        DiskBuffer reader = new DiskBuffer(file, 1024L * 1024L, capture.warnings());
        reader.reload();

        List<RedstatEvent> requeued = EventQueue.instance().drain(10);
        assertEquals(2, requeued.size());
        assertEquals("evt-0100", requeued.get(0).eventId());
        assertEquals("evt-0101", requeued.get(1).eventId());
        assertEquals(0, reader.size());
    }

    @Test
    void zeroBudgetDropsEverythingWithoutThrowing() throws IOException {
        DiskBuffer buffer = new DiskBuffer(file, 0L, capture.warnings());
        assertTrue(buffer.append(event("evt-0200")));
        assertEquals(0, buffer.size());
        assertEquals(1, buffer.droppedCount());
        assertEquals(0L, Files.size(file));
    }
}
