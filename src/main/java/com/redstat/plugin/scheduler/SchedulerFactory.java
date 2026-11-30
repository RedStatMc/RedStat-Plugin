package com.redstat.plugin.scheduler;

import org.bukkit.plugin.Plugin;

import java.util.logging.Level;

/**
 * One-time Folia detection at enable time. The result is cached for the life
 * of the classloader.
 */
public final class SchedulerFactory {

    /** Folia-only class; absent from Paper and Paper forks. */
    private static final String FOLIA_MARKER = "io.papermc.paper.threadedregions.RegionizedServer";

    private static volatile Boolean foliaDetected;

    private SchedulerFactory() {
    }

    /** Detect once and return the matching scheduler implementation. */
    public static Scheduler detect(Plugin plugin) {
        if (isFolia()) {
            try {
                return new FoliaScheduler(plugin);
            } catch (RuntimeException e) {
                // Never fall back to the Bukkit scheduler on Folia: it is unsupported there.
                plugin.getLogger().log(Level.SEVERE,
                        "Folia detected but its scheduler could not be resolved via reflection. "
                                + "Telemetry tasks are disabled; the Bukkit scheduler will not be used.", e);
                return disabledFoliaScheduler();
            }
        }
        return new BukkitScheduler(plugin);
    }

    /** Cached, thread-safe Folia detection. */
    public static boolean isFolia() {
        Boolean cached = foliaDetected;
        if (cached == null) {
            synchronized (SchedulerFactory.class) {
                cached = foliaDetected;
                if (cached == null) {
                    cached = detectFolia();
                    foliaDetected = cached;
                }
            }
        }
        return cached;
    }

    private static boolean detectFolia() {
        try {
            Class.forName(FOLIA_MARKER);
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /** Test hook to re-run detection with a different classpath. */
    public static void resetForTests() {
        foliaDetected = null;
    }

    private static Scheduler disabledFoliaScheduler() {
        return new Scheduler() {
            @Override
            public void runAsync(Runnable task) {
                // Intentionally disabled; see the SEVERE log above.
            }

            @Override
            public void runTimerAsync(Runnable task, long delayTicks, long periodTicks) {
                // Intentionally disabled; see the SEVERE log above.
            }

            @Override
            public void runOnRegion(Runnable task) {
                // Intentionally disabled; see the SEVERE log above.
            }

            @Override
            public boolean isFolia() {
                return true;
            }
        };
    }
}
