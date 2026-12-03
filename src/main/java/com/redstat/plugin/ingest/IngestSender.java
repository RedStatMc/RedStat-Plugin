package com.redstat.plugin.ingest;

import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.queue.HeartbeatQueue;

import java.util.List;

/**
 * Async timer body that moves queued telemetry to the ingest API.
 *
 * <p>Events are taken from the in-memory queue only when a send is actually
 * attempted. They keep their original {@code event_id} through retries and disk
 * buffering, so API deduplication prevents double counting. Retryable failures
 * are buffered or re-queued; a permanent 4xx is terminal and is discarded with
 * a rate-limited warning so an invalid payload cannot loop forever.
 */
public final class IngestSender implements Runnable {

    /** The API's hard cap; the configured batch size is clamped to this. */
    private static final int MAX_BATCH_SIZE = 1000;

    private final IngestClient client;
    private final ConfigManager config;
    private final WarningLogger warnings;
    private final DiskBuffer diskBuffer;
    private final EventQueue events;
    private final HeartbeatQueue heartbeats;

    public IngestSender(IngestClient client, ConfigManager config, WarningLogger warnings,
                        DiskBuffer diskBuffer) {
        this(client, config, warnings, diskBuffer, EventQueue.instance(), HeartbeatQueue.instance());
    }

    /** Testable constructor with explicit queues. */
    public IngestSender(IngestClient client, ConfigManager config, WarningLogger warnings,
                        DiskBuffer diskBuffer, EventQueue events, HeartbeatQueue heartbeats) {
        this.client = client;
        this.config = config;
        this.warnings = warnings;
        this.diskBuffer = diskBuffer;
        this.events = events;
        this.heartbeats = heartbeats;
    }

    @Override
    public void run() {
        try {
            sendEvents();
        } catch (Exception e) {
            warn("ingest.sender_events", "Event flush failed ("
                    + e.getClass().getSimpleName() + "); telemetry stays queued");
        }
        try {
            sendHeartbeats();
        } catch (Exception e) {
            warn("ingest.sender_heartbeats", "Heartbeat flush failed ("
                    + e.getClass().getSimpleName() + "); telemetry stays queued");
        }
    }

    private void sendEvents() {
        if (!keyUsable()) {
            return;
        }
        List<RedstatEvent> batch = events.drain(batchSize());
        if (batch.isEmpty()) {
            return;
        }
        IngestClient.SendOutcome outcome = client.sendEventsOutcome(batch);
        if (outcome == IngestClient.SendOutcome.OK) {
            return;
        }
        if (outcome == IngestClient.SendOutcome.PERMANENT) {
            warnPermanent("ingest.permanent_rejection", batch.size(), "event(s)");
            return;
        }
        if (!diskBuffer.appendAll(batch)) {
            int restored = 0;
            for (RedstatEvent event : batch) {
                if (events.offer(event)) {
                    restored++;
                }
            }
            warn("ingest.buffer_failed", "Could not write " + batch.size()
                    + " event(s) to the disk buffer; kept " + restored + " in memory");
        }
    }

    private void sendHeartbeats() {
        if (!keyUsable()) {
            return;
        }
        List<HeartbeatSample> batch = heartbeats.drain(batchSize());
        if (batch.isEmpty()) {
            return;
        }
        IngestClient.SendOutcome outcome = client.sendHeartbeatsOutcome(batch);
        if (outcome == IngestClient.SendOutcome.OK) {
            return;
        }
        if (outcome == IngestClient.SendOutcome.PERMANENT) {
            warnPermanent("ingest.heartbeat_rejected", batch.size(), "heartbeat(s)");
            return;
        }
        int restored = 0;
        for (HeartbeatSample sample : batch) {
            if (heartbeats.offer(sample)) {
                restored++;
            }
        }
        warn("ingest.heartbeat_failed", "Could not deliver " + batch.size()
                + " heartbeat(s); kept " + restored + " in the queue");
    }

    /**
     * Manual dump: reload the disk buffer, then keep sending batches until both
     * queues are empty or no further progress can be made. Must run off the
     * server tick thread. Returns the number of successful loop iterations.
     */
    public int flushAll() {
        diskBuffer.reload();
        int iterations = 0;
        for (int attempt = 0; attempt < 64; attempt++) {
            int before = events.size() + heartbeats.size();
            if (before == 0) {
                break;
            }
            run();
            iterations++;
            int after = events.size() + heartbeats.size();
            if (after >= before) {
                // Retryable failure / invalid key: stop rather than spin.
                break;
            }
        }
        return iterations;
    }

    /**
     * Best-effort shutdown: move any still-queued events to disk without any
     * network call or retry sleep, so disable never blocks server shutdown.
     */
    public void drainToDiskBuffer() {
        try {
            while (true) {
                List<RedstatEvent> batch = events.drain(MAX_BATCH_SIZE);
                if (batch.isEmpty()) {
                    return;
                }
                if (!diskBuffer.appendAll(batch)) {
                    for (RedstatEvent event : batch) {
                        events.offer(event);
                    }
                    warn("ingest.buffer_failed", "Could not persist " + batch.size()
                            + " event(s) at shutdown; kept in memory");
                    return;
                }
            }
        } catch (Exception e) {
            warn("ingest.shutdown_flush", "Shutdown flush failed ("
                    + e.getClass().getSimpleName() + ")");
        }
    }

    private boolean keyUsable() {
        String key = config.getApiKey();
        if (key == null || key.isBlank()) {
            warn("ingest.no_key", "API key is not configured; telemetry is being held locally");
            return false;
        }
        client.setKey(key);
        if (client.isKeyInvalid()) {
            warn("ingest.invalid_key", "API key is invalid; telemetry is being held locally"
                    + " until the key is changed");
            return false;
        }
        return true;
    }

    private int batchSize() {
        int configured = config.getBatchSize();
        if (configured < 1) {
            return 1;
        }
        return Math.min(configured, MAX_BATCH_SIZE);
    }

    private void warn(String reason, String message) {
        if (warnings != null) {
            warnings.warn(reason, message);
        }
    }

    /** Terminal 4xx: drop the batch with one rate-limited warning, never re-buffer it. */
    private void warnPermanent(String reason, int count, String unit) {
        warn(reason, "Discarded " + count + " " + unit
                + " permanently rejected by the ingest API; fix the payload before retrying");
    }
}
