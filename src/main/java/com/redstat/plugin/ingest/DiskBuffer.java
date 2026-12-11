package com.redstat.plugin.ingest;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Durable, size-capped JSONL fallback for events that could not be delivered.
 *
 * <p>Each line is one canonical {@code EventIn} object, including its original
 * {@code event_id}, so the API deduplicates anything retried after a restart.
 * All mutable operations are synchronized; no I/O ever happens on a server
 * thread because the sender runs on the async scheduler.
 */
public final class DiskBuffer {

    private static final Path DEFAULT_FILE = Path.of("plugins", "Redstat", "buffer", "events.jsonl");

    private final Path file;
    private final long maxBytes;
    private final WarningLogger warnings;
    private final Gson gson = new Gson();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong malformedSkipped = new AtomicLong();

    private long lines;
    private long bytes;

    public DiskBuffer(long maxSizeMb, WarningLogger warnings) {
        this(DEFAULT_FILE, Math.multiplyExact(Math.max(0L, maxSizeMb), 1024L * 1024L), warnings);
    }

    /** Exact byte budget with a custom path (used by tests). */
    public DiskBuffer(Path file, long maxBytes, WarningLogger warnings) {
        this.file = file;
        this.maxBytes = Math.max(0L, maxBytes);
        this.warnings = warnings;
    }

    public Path file() {
        return file;
    }

    public synchronized int size() {
        return (int) Math.min(Integer.MAX_VALUE, lines);
    }

    public synchronized long byteSize() {
        return bytes;
    }

    /** Number of oldest events discarded by the size cap. */
    public long droppedCount() {
        return dropped.get();
    }

    /** Number of unparsable lines seen during the last reload. */
    public long malformedSkipped() {
        return malformedSkipped.get();
    }

    /** Append one event. Returns false when the disk write failed. */
    public boolean append(RedstatEvent event) {
        if (event == null) {
            return false;
        }
        return appendAll(List.of(event));
    }

    /**
     * Append events as JSONL, then enforce the size cap. Returns false only on
     * I/O failure; the caller must then keep the events somewhere else.
     */
    public synchronized boolean appendAll(List<RedstatEvent> events) {
        if (events == null || events.isEmpty()) {
            return true;
        }
        List<String> encoded = new ArrayList<>(events.size());
        for (RedstatEvent event : events) {
            encoded.add(event.toJson());
        }
        try {
            ensureParent();
            try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                for (String line : encoded) {
                    writer.write(line);
                    writer.write('\n');
                    lines++;
                    bytes += utf8Length(line) + 1L;
                }
            }
        } catch (IOException | SecurityException e) {
            // A partial write may have flushed any prefix of the batch. Recount
            // the file instead of assuming every encoded line was written, which
            // could otherwise make the accounting negative and skip the size cap.
            recount();
            warn("ingest.buffer_io", "Could not write the disk buffer; keeping events in memory"
                    + " (" + e.getClass().getSimpleName() + ")");
            return false;
        }
        enforceCap();
        return true;
    }

    /**
     * Load buffered lines into {@link EventQueue#instance()} at startup, keeping
     * each {@code event_id}. Malformed lines are counted and warned about once.
     * The JSONL file is emptied because ownership of those events moves to the
     * in-memory queue.
     */
    public synchronized void reload() {
        if (!Files.exists(file)) {
            return;
        }
        int skipped = 0;
        int requeued = 0;
        int overflow = 0;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank()) {
                    continue;
                }
                RedstatEvent event = parse(line);
                if (event == null) {
                    skipped++;
                    continue;
                }
                if (EventQueue.instance().offer(event)) {
                    requeued++;
                } else {
                    overflow++;
                }
            }
            Files.write(file, new byte[0]);
            lines = 0;
            bytes = 0;
        } catch (IOException | SecurityException e) {
            warn("ingest.buffer_io", "Could not read the disk buffer"
                    + " (" + e.getClass().getSimpleName() + ")");
            return;
        }

        malformedSkipped.addAndGet(skipped);
        dropped.addAndGet(overflow);
        if (skipped > 0) {
            warn("ingest.buffer_malformed", "Skipped " + skipped + " malformed buffered event(s)");
        }
        if (overflow > 0) {
            warn("ingest.buffer_full", "Event queue full; dropped " + overflow
                    + " buffered event(s) during reload");
        }
    }

    /** Best-effort resynchronisation of the in-memory counters after an I/O error. */
    private void recount() {
        long count = 0L;
        long total = 0L;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                count++;
                total += utf8Length(line) + 1L;
            }
        } catch (IOException | SecurityException e) {
            // The file may not exist or be readable; keep the previous counters
            // rather than inventing a size.
            return;
        }
        lines = count;
        bytes = total;
    }

    /** Drop the oldest lines until the file fits its byte budget. */
    private void enforceCap() {
        if (bytes <= maxBytes) {
            return;
        }
        List<String> current;
        try {
            current = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (IOException | SecurityException e) {
            warn("ingest.buffer_io", "Could not enforce the disk buffer cap"
                    + " (" + e.getClass().getSimpleName() + ")");
            return;
        }

        long total = 0L;
        for (String line : current) {
            total += utf8Length(line) + 1L;
        }
        int removed = 0;
        while (total > maxBytes && !current.isEmpty()) {
            total -= utf8Length(current.remove(0)) + 1L;
            removed++;
        }
        if (removed == 0) {
            return;
        }

        StringBuilder rewritten = new StringBuilder((int) Math.min(total, 1 << 20));
        for (String line : current) {
            rewritten.append(line).append('\n');
        }
        try {
            rewriteAtomically(rewritten.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | SecurityException e) {
            warn("ingest.buffer_io", "Could not trim the disk buffer"
                    + " (" + e.getClass().getSimpleName() + ")");
            return;
        }
        lines = current.size();
        bytes = total;
        dropped.addAndGet(removed);
        warn("ingest.buffer_full", "Disk buffer at its size cap; dropped " + removed
                + " oldest event(s)");
    }

    private void rewriteAtomically(byte[] content) throws IOException {
        ensureParent();
        Path temp = Files.createTempFile(file.getParent(), "redstat-buffer-", ".tmp");
        try {
            Files.write(temp, content);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void ensureParent() throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
    }

    private void warn(String reason, String message) {
        if (warnings != null) {
            warnings.warn(reason, message);
        }
    }

    private static int utf8Length(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private RedstatEvent parse(String line) {
        try {
            JsonElement element = JsonParser.parseString(line);
            if (element == null || !element.isJsonObject()) {
                return null;
            }
            JsonObject object = element.getAsJsonObject();
            String type = required(object, "type");
            String eventId = required(object, "event_id");
            String playerUuid = required(object, "player_uuid");
            String sessionId = required(object, "session_id");
            String occurredAt = required(object, "occurred_at");
            if (type == null || eventId == null || playerUuid == null
                    || sessionId == null || occurredAt == null) {
                return null;
            }

            String domain = null;
            JsonElement domainElement = object.get("domain");
            if (domainElement != null && domainElement.isJsonPrimitive()) {
                domain = domainElement.getAsString();
            }

            // IP and player name are join-only; preserve them across disk
            // buffering so a retried join still carries country attribution
            // and the profile label. Never logged.
            String ip = null;
            String playerName = null;
            if ("join".equals(type)) {
                JsonElement ipElement = object.get("ip");
                if (ipElement != null && ipElement.isJsonPrimitive()) {
                    ip = ipElement.getAsString();
                }
                JsonElement nameElement = object.get("player_name");
                if (nameElement != null && nameElement.isJsonPrimitive()) {
                    playerName = nameElement.getAsString();
                }
            }

            Map<String, Object> metadata = Map.of();
            JsonElement metadataElement = object.get("metadata");
            if (metadataElement != null && metadataElement.isJsonObject()) {
                Map<String, Object> parsed = gson.fromJson(metadataElement,
                        new TypeToken<Map<String, Object>>() { }.getType());
                if (parsed != null) {
                    metadata = parsed;
                }
            }
            return new RedstatEvent(type, eventId, playerUuid, sessionId,
                    occurredAt, domain, metadata, ip, playerName);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String required(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        String value = element.getAsString();
        return value == null || value.isEmpty() ? null : value;
    }
}
