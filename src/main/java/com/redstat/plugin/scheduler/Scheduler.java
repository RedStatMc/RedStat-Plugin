package com.redstat.plugin.scheduler;

/**
 * Server-agnostic scheduler abstraction.
 *
 * <p><strong>Folia:</strong> the Bukkit scheduler must never be used on a
 * Folia server - it throws {@link UnsupportedOperationException} because each
 * region owns its own tick loop. {@link FoliaScheduler} therefore calls Folia's
 * global region scheduler reflectively, and no Bukkit scheduler call is made
 * anywhere on the Folia path. Ticks are converted to milliseconds (1 tick =
 * 50 ms) by the Folia implementation because Folia's API uses {@code TimeUnit}.
 */
public interface Scheduler {

    /** Run a short, non-blocking task off the main/region thread. */
    void runAsync(Runnable task);

    /** Run a repeating async task. {@code delayTicks >= 0}, {@code periodTicks > 0}. */
    void runTimerAsync(Runnable task, long delayTicks, long periodTicks);

    /**
     * Run a short task on the Paper main thread, where world/entity/chunk state
     * may be read. Keep it brief; do not perform I/O.
     *
     * <p>Folia has no universal region-owning thread for a no-argument task:
     * its global region thread must never read another region's entities or
     * chunks. Implementations therefore reject this method on Folia, and
     * callers must leave cross-region collection explicitly unavailable.
     */
    void runOnRegion(Runnable task);

    /** True when this scheduler is the reflective Folia implementation. */
    boolean isFolia();
}
