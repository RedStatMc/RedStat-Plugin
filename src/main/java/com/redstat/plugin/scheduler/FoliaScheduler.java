package com.redstat.plugin.scheduler;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Folia scheduler adapter implemented entirely with reflection: the plugin jar
 * compiles against Paper API only and has no compile-time Folia dependency.
 *
 * <p>Resolution path: {@code Bukkit.getServer().getGlobalRegionScheduler()},
 * then {@code GlobalRegionScheduler.execute(Plugin, Runnable)} and
 * {@code GlobalRegionScheduler.runAtFixedRate(Plugin, Consumer, long, long, TimeUnit)}.
 * No Bukkit scheduler method is ever called from this class.
 *
 * <p>Folia's API takes a {@link TimeUnit}, while our {@link Scheduler} contract
 * is in ticks, so ticks are converted at 50 ms per tick.
 */
public final class FoliaScheduler implements Scheduler {

    private static final long MILLIS_PER_TICK = 50L;

    private final Plugin plugin;
    private final Object globalRegionScheduler;
    private final Method executeMethod;
    private final Method fixedRateMethod;

    public FoliaScheduler(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");

        Object server = Bukkit.getServer();
        Object scheduler;
        try {
            Method accessor = server.getClass().getMethod("getGlobalRegionScheduler");
            scheduler = accessor.invoke(server);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "Folia detected but getGlobalRegionScheduler() could not be resolved", e);
        }
        if (scheduler == null) {
            throw new IllegalStateException("Folia returned a null GlobalRegionScheduler");
        }
        this.globalRegionScheduler = scheduler;

        try {
            this.executeMethod = scheduler.getClass().getMethod("execute", Plugin.class, Runnable.class);
            this.fixedRateMethod = scheduler.getClass().getMethod(
                    "runAtFixedRate", Plugin.class, Consumer.class,
                    long.class, long.class, TimeUnit.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Folia GlobalRegionScheduler API mismatch", e);
        }
    }

    @Override
    public void runAsync(Runnable task) {
        call(executeMethod, globalRegionScheduler, plugin, task);
    }

    @Override
    public void runTimerAsync(Runnable task, long delayTicks, long periodTicks) {
        if (delayTicks < 0) {
            throw new IllegalArgumentException("delayTicks must be >= 0");
        }
        if (periodTicks <= 0) {
            throw new IllegalArgumentException("periodTicks must be > 0");
        }
        Consumer<Object> consumer = ignored -> task.run();
        call(fixedRateMethod, globalRegionScheduler, plugin, consumer,
                Math.multiplyExact(delayTicks, MILLIS_PER_TICK),
                Math.multiplyExact(periodTicks, MILLIS_PER_TICK),
                TimeUnit.MILLISECONDS);
    }

    @Override
    public boolean isFolia() {
        return true;
    }

    private static Object call(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot access Folia scheduler method " + method.getName(), e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Folia scheduler method " + method.getName() + " failed", cause);
        }
    }
}
