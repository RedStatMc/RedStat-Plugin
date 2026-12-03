package com.redstat.plugin.performance;

import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.ingest.IngestClient;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.PerformanceSample;
import com.redstat.plugin.scheduler.Scheduler;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Owns all performance timers, the bounded sample queue and batched upload.
 *
 * <p>Every timer is registered through the existing {@link Scheduler}
 * abstraction (never the Bukkit scheduler directly) and the actual work is
 * handed to {@code runAsync}, so collection and HTTP never run on the tick
 * thread. The ingest client's existing auth/retry transport is reused; there
 * is no second HTTP implementation. Failures only produce rate-limited
 * warnings and never disable the plugin or its join/quit/heartbeat ingest.
 */
public final class PerformanceScheduler {

    static final int MAX_QUEUED_SAMPLES = 200;
    static final int SEND_BATCH_SIZE = 20;
    static final long SAMPLE_PERIOD_TICKS = 20L;

    private final ConfigManager config;
    private final Scheduler scheduler;
    private final WarningLogger warnings;
    private final IngestClient ingestClient;
    private final PerformanceAggregator aggregator;
    private final PerformanceSampleQueue queue = new PerformanceSampleQueue(MAX_QUEUED_SAMPLES);

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean sending = new AtomicBoolean(false);
    private final AtomicLong sent = new AtomicLong();
    private final AtomicReference<Map<String, Object>> latestJvm =
            new AtomicReference<>(Availability.unavailable("not_collected"));
    private final AtomicReference<Map<String, Object>> latestGc =
            new AtomicReference<>(Availability.unavailable("not_collected"));
    private final AtomicReference<Map<String, Object>> latestWorld =
            new AtomicReference<>(Availability.unavailable("not_collected"));
    private final AtomicReference<Map<String, Object>> latestEntities =
            new AtomicReference<>(Availability.unavailable("not_collected"));
    private final AtomicReference<Map<String, Object>> latestChunks =
            new AtomicReference<>(Availability.unavailable("not_collected"));

    /** Production constructor. */
    public PerformanceScheduler(ConfigManager config, Scheduler scheduler, WarningLogger warnings,
                                IngestClient ingestClient) {
        this(config, scheduler, warnings, ingestClient, createAggregator(config, scheduler.isFolia(), warnings));
    }

    /** Testable constructor with a fully injected aggregator. */
    public PerformanceScheduler(ConfigManager config, Scheduler scheduler, WarningLogger warnings,
                                IngestClient ingestClient, PerformanceAggregator aggregator) {
        this.config = config;
        this.scheduler = scheduler;
        this.warnings = warnings;
        this.ingestClient = ingestClient;
        this.aggregator = aggregator;
        if (scheduler.isFolia()) {
            // These sections are never scheduled on Folia; use the same stable
            // reason the collectors would return instead of "not_collected".
            latestWorld.set(Availability.unavailable("cross_region_collection_disabled_on_folia"));
            latestEntities.set(Availability.unavailable("cross_region_collection_disabled_on_folia"));
            latestChunks.set(Availability.unavailable("cross_region_collection_disabled_on_folia"));
        }
    }

    /** Registers the timers. Safe to call more than once; a no-op when disabled. */
    public void start() {
        if (!config.isPerformanceEnabled() || !running.compareAndSet(false, true)) {
            return;
        }
        long summary = ticks(config.getPerformanceIntervalSummarySeconds());
        schedule(this::sampleTickTimes, SAMPLE_PERIOD_TICKS, SAMPLE_PERIOD_TICKS);
        schedule(this::collectSummary, summary, summary);
        schedule(this::collectJvm, ticks(config.getPerformanceIntervalJvmSeconds()),
                ticks(config.getPerformanceIntervalJvmSeconds()));
        schedule(this::collectGc, ticks(config.getPerformanceIntervalGcSeconds()),
                ticks(config.getPerformanceIntervalGcSeconds()));
        if (config.isPerformanceAdvancedEnabled() && !scheduler.isFolia()) {
            long world = ticks(config.getPerformanceIntervalWorldSeconds());
            long chunk = ticks(config.getPerformanceIntervalChunkSeconds());
            schedule(this::collectWorld, world, world);
            if (config.isPerformanceEntitiesEnabled()) {
                schedule(this::collectEntities, world, world);
            }
            if (config.isPerformanceChunksEnabled()) {
                schedule(this::collectChunks, chunk, chunk);
            }
        }
        // Batched transmission uses the summary interval; the queue is bounded.
        schedule(this::sendBatch, summary, summary);

        // Send an initial sample immediately on startup, not only after the
        // first full interval, so a freshly enabled server shows data at once.
        try {
            offTick(this::runInitialCollectionSafely);
        } catch (RuntimeException e) {
            warn("performance.initial_failed", "Initial performance sample could not be scheduled");
        }
    }

    /** Collect once and send right after startup; never throws. */
    private void runInitialCollectionSafely() {
        try {
            runInitialCollection();
        } catch (RuntimeException | LinkageError e) {
            warn("performance.initial_failed", "Initial performance collection could not run");
        }
    }

    private void runInitialCollection() {
        if (!running.get()) {
            return;
        }
        try { sampleTickTimes(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
        try { collectJvm(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
        try { collectGc(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
        if (config.isPerformanceAdvancedEnabled() && !scheduler.isFolia()) {
            try { collectWorld(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            if (config.isPerformanceEntitiesEnabled()) {
                try { collectEntities(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            }
            if (config.isPerformanceChunksEnabled()) {
                try { collectChunks(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            }
        }
        try { collectSummary(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
        sendBatchSafely();
    }

    /** Best-effort final flush on disable; never blocks the caller. */
    public void stop() {
        running.set(false);
        flush();
    }

    /**
     * Manual dump: collect every enabled section once, then drain the bounded
     * queue immediately. Runs off-tick; each send still goes through the shared
     * authenticated/retrying client. Safe to call while normal timers run.
     */
    public void dumpNow() {
        if (!running.get()) {
            return;
        }
        offTick(() -> {
            if (!running.get()) {
                return;
            }
            try { sampleTickTimes(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            try { collectJvm(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            try { collectGc(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            if (config.isPerformanceAdvancedEnabled()) {
                try { collectWorld(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
                try { collectEntities(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
                try { collectChunks(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            }
            try { collectSummary(); } catch (RuntimeException | LinkageError e) { /* best effort */ }
            for (int attempt = 0; attempt < 64; attempt++) {
                if (queue.size() == 0) {
                    break;
                }
                int before = queue.size();
                try {
                    sendBatch();
                } catch (RuntimeException | LinkageError e) {
                    warn("performance.dump_failed", "Performance dump could not send a batch");
                    break;
                }
                if (queue.size() >= before) {
                    break;
                }
            }
        });
    }

    /** Schedules one non-blocking send attempt (also usable for manual flushes). */
    public void flush() {
        Runnable flush = this::sendBatchSafely;
        try {
            offTick(flush);
        } catch (RuntimeException e) {
            // During onDisable the plugin scheduler rejects new tasks. A final
            // best-effort attempt on the common pool must not block shutdown.
            try {
                CompletableFuture.runAsync(flush);
            } catch (RuntimeException fallbackFailure) {
                warn("performance.flush_failed", "Performance flush could not be scheduled");
            }
        }
    }

    /** Current queue/send status for {@code /redstat performance}. */
    public boolean enabled() {
        return config.isPerformanceEnabled();
    }

    public String platform() {
        return aggregator.provider().platform();
    }

    public int queued() {
        return queue.size();
    }

    public long dropped() {
        return queue.droppedCount();
    }

    public long sent() {
        return sent.get();
    }

    public long summaryIntervalSeconds() {
        return config.getPerformanceIntervalSummarySeconds();
    }

    private void schedule(Runnable task, long delayTicks, long periodTicks) {
        try {
            scheduler.runTimerAsync(() -> runAsync(task), delayTicks, periodTicks);
        } catch (RuntimeException e) {
            warn("performance.timer_failed", "A performance timer could not be registered");
        }
    }

    private void runAsync(Runnable task) {
        try {
            offTick(() -> {
                try {
                    task.run();
                } catch (RuntimeException | LinkageError e) {
                    warn("performance.task_failed", "A performance collection task failed");
                }
            });
        } catch (RuntimeException e) {
            warn("performance.task_failed", "A performance collection task could not be scheduled");
        }
    }

    /**
     * Paper's {@code runAsync} is a real async thread. Folia's global-region
     * scheduler executes on a tick thread, so its work is handed to the JDK's
     * common pool instead: no HTTP, JVM or GC work can block a region tick.
     */
    private void offTick(Runnable task) {
        if (scheduler.isFolia()) {
            CompletableFuture.runAsync(task);
        } else {
            scheduler.runAsync(task);
        }
    }

    private void sampleTickTimes() {
        if (!running.get()) {
            return;
        }
        aggregator.sampleTickTimes(aggregator.provider().read());
    }

    private void collectSummary() {
        if (!running.get()) {
            return;
        }
        PerformanceSample sample = aggregator.collect(new PerformanceAggregator.Parts(
                latestJvm.get(), latestGc.get(), latestWorld.get(),
                latestEntities.get(), latestChunks.get()));
        if (!queue.offer(sample)) {
            warn("performance.queue_full", "A performance sample was dropped");
        }
    }

    private void collectJvm() {
        if (!running.get()) {
            return;
        }
        latestJvm.set(aggregator.collectJvm());
    }

    private void collectGc() {
        if (!running.get()) {
            return;
        }
        latestGc.set(aggregator.collectGc());
    }

    private void collectWorld() {
        if (!running.get()) {
            return;
        }
        // Paper: the main thread. Folia has no universal region thread and
        // cross-region reads from the global region are unsafe, so collection
        // stays explicitly unavailable instead of guessing a region.
        if (scheduler.isFolia()) {
            latestWorld.set(Availability.unavailable("cross_region_collection_disabled_on_folia"));
            return;
        }
        scheduler.runOnRegion(() -> {
            try { latestWorld.set(aggregator.collectWorld()); }
            catch (RuntimeException | LinkageError e) { /* keep last good snapshot */ }
        });
    }

    private void collectEntities() {
        if (!running.get()) {
            return;
        }
        if (scheduler.isFolia()) {
            latestEntities.set(Availability.unavailable("cross_region_collection_disabled_on_folia"));
            return;
        }
        scheduler.runOnRegion(() -> {
            try { latestEntities.set(aggregator.collectEntities()); }
            catch (RuntimeException | LinkageError e) { /* keep last good snapshot */ }
        });
    }

    private void collectChunks() {
        if (!running.get()) {
            return;
        }
        if (scheduler.isFolia()) {
            latestChunks.set(Availability.unavailable("cross_region_collection_disabled_on_folia"));
            return;
        }
        scheduler.runOnRegion(() -> {
            try { latestChunks.set(aggregator.collectChunks()); }
            catch (RuntimeException | LinkageError e) { /* keep last good snapshot */ }
        });
    }

    private void sendBatchSafely() {
        try {
            sendBatch();
        } catch (RuntimeException | LinkageError e) {
            warn("performance.send_failed", "Performance batch could not be sent");
        }
    }

    private void sendBatch() {
        // A fixed-rate timer can overlap a slow HTTP attempt, and stop()/manual
        // flushes can race it. One sender at a time prevents the same head batch
        // from being posted twice and then removing the wrong samples.
        if (!sending.compareAndSet(false, true)) {
            return;
        }
        try {
            List<PerformanceSample> batch = queue.peek(SEND_BATCH_SIZE);
            if (batch.isEmpty()) {
                return;
            }
            // The key may have changed via /redstat setkey or config reload;
            // IngestSender already does this for events/heartbeats. Reuse that
            // behavior so performance payloads are not stuck on a stale or
            // previously rejected key until restart.
            ingestClient.setKey(config.getApiKey());
            IngestClient.SendOutcome outcome = ingestClient.sendPerformance(batch);
            if (outcome == IngestClient.SendOutcome.OK) {
                queue.removeSent(batch);
                sent.addAndGet(batch.size());
                return;
            }
            if (outcome == IngestClient.SendOutcome.PERMANENT) {
                queue.removeSent(batch);
                warn("performance.rejected",
                        "A performance batch was permanently rejected and discarded");
                return;
            }
            // Auth, missing key, retryable errors and bad URLs keep the batch queued.
            warn("performance.send_failed",
                    "Performance batch could not be sent; it stays in the bounded queue");
        } finally {
            sending.set(false);
        }
    }

    private static PerformanceAggregator createAggregator(ConfigManager config, boolean folia,
                                                          WarningLogger warnings) {
        PerformanceProvider provider = folia
                ? new FoliaPerformanceProvider()
                : new PaperPerformanceProvider();
        boolean advanced = config.isPerformanceAdvancedEnabled();
        return new PerformanceAggregator(
                new TickSampler(),
                provider,
                new JvmMetricsCollector(),
                new GcMetricsCollector(),
                new WorldMetricsCollector(advanced, folia, warnings),
                new EntityMetricsCollector(config.isPerformanceEntitiesEnabled(),
                        advanced, folia, warnings),
                new ChunkMetricsCollector(config.isPerformanceChunksEnabled(),
                        advanced, folia, warnings),
                new PerformancePayloadBuilder());
    }

    private static long ticks(long seconds) {
        long clamped = Math.max(1L, Math.min(3_600L, seconds));
        return Math.max(1L, clamped * 20L);
    }

    private void warn(String reason, String message) {
        if (warnings != null) {
            warnings.warn(reason, message);
        }
    }
}
