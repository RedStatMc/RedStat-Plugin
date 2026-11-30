package com.redstat.plugin.scheduler;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/** Scheduler implementation for Paper and standard Bukkit forks. */
public final class BukkitScheduler implements Scheduler {

    private final Plugin plugin;

    public BukkitScheduler(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void runAsync(Runnable task) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    @Override
    public void runTimerAsync(Runnable task, long delayTicks, long periodTicks) {
        validateTimer(delayTicks, periodTicks);
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks);
    }

    @Override
    public void runOnRegion(Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @Override
    public boolean isFolia() {
        return false;
    }

    private static void validateTimer(long delayTicks, long periodTicks) {
        if (delayTicks < 0) {
            throw new IllegalArgumentException("delayTicks must be >= 0");
        }
        if (periodTicks <= 0) {
            throw new IllegalArgumentException("periodTicks must be > 0");
        }
    }
}
