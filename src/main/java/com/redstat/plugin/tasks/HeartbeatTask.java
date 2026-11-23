package com.redstat.plugin.tasks;

import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.queue.HeartbeatQueue;
import com.redstat.plugin.util.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.Server;

import java.util.function.IntSupplier;

/**
 * A periodic, non-blocking online-count heartbeat.
 *
 * <p>The task does exactly two things: read the online player count and enqueue
 * one {@link HeartbeatSample}. There is no network I/O, no world mutation and
 * no blocking work. On Folia, {@code RedstatPlugin} submits this through the
 * {@link com.redstat.plugin.scheduler.Scheduler} abstraction's global-region
 * timer, never through the Bukkit scheduler.
 */
public final class HeartbeatTask implements Runnable {

    private static final String FULL_REASON = "heartbeat-queue-full";
    private static final String READ_REASON = "heartbeat-count-read-failed";

    private final IntSupplier onlineCount;
    private final HeartbeatQueue queue;
    private final WarningLogger warnings;

    /** Production constructor: Bukkit's online count and the shared singleton queue. */
    public HeartbeatTask(WarningLogger warnings) {
        this(onlineCountFromBukkit(), HeartbeatQueue.instance(), warnings);
    }

    /** Testable constructor with an injected count source and queue. */
    HeartbeatTask(IntSupplier onlineCount, HeartbeatQueue queue, WarningLogger warnings) {
        this.onlineCount = onlineCount;
        this.queue = queue;
        this.warnings = warnings;
    }

    /**
     * Reads the server's online count defensively: a missing server (unit tests,
     * shutdown races) is treated as zero rather than throwing on the timer thread.
     */
    private static IntSupplier onlineCountFromBukkit() {
        return () -> {
            Server server = Bukkit.getServer();
            return server == null ? 0 : server.getOnlinePlayers().size();
        };
    }

    @Override
    public void run() {
        int count;
        try {
            count = Math.max(0, onlineCount.getAsInt());
        } catch (RuntimeException e) {
            // A telemetry timer must never crash the server because of a read failure.
            warnings.warn(READ_REASON, "Could not read online player count ("
                    + e.getClass().getSimpleName() + "); heartbeat skipped.");
            return;
        }
        HeartbeatSample sample = buildSample(count);
        if (!queue.offer(sample)) {
            // Queue capacity is shared; WarningLogger rate-limits repeated rejections.
            warnings.warn(FULL_REASON, "Heartbeat queue is full; sample dropped.");
        }
    }

    /** Builds one sample with the current ISO-8601 UTC timestamp. */
    HeartbeatSample buildSample(int online) {
        return new HeartbeatSample(online, TimeUtil.nowIso());
    }
}
