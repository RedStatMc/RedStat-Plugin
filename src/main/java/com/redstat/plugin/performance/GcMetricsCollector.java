package com.redstat.plugin.performance;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Per-collector GC counts and durations with interval deltas.
 *
 * <p>The first snapshot has no deltas; later snapshots subtract the previous
 * counter values (clamped when a collector restarts). Some JDKs expose the
 * last collection's duration; when it exceeds the threshold a cumulative
 * long-event counter is incremented. Nothing is inferred when the API is absent.
 */
public final class GcMetricsCollector {

    public static final long LONG_EVENT_THRESHOLD_MS = 100L;

    private final List<GarbageCollectorMXBean> beans;
    private final LongSupplier clock;
    private final Map<String, long[]> previous = new LinkedHashMap<>();
    private long longEvents;
    private Long lastLongEventAtMs;

    public GcMetricsCollector() {
        this(ManagementFactory.getGarbageCollectorMXBeans(), System::currentTimeMillis);
    }

    public GcMetricsCollector(List<GarbageCollectorMXBean> beans) {
        this(beans, System::currentTimeMillis);
    }

    /** Testable constructor; the clock is used only for long-event timestamps. */
    public GcMetricsCollector(List<GarbageCollectorMXBean> beans, LongSupplier clock) {
        this.beans = beans == null ? List.of() : List.copyOf(beans);
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    /** Collects one snapshot; never throws. */
    public synchronized Map<String, Object> collect() {
        try {
            List<Map<String, Object>> collectors = new ArrayList<>();
            for (GarbageCollectorMXBean bean : beans) {
                if (bean == null) {
                    continue;
                }
                String name = bean.getName();
                if (name == null || name.isBlank()) {
                    name = "gc_" + collectors.size();
                }
                long count = Math.max(0L, bean.getCollectionCount());
                long duration = Math.max(0L, bean.getCollectionTime());
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("name", name);
                entry.put("collection_count", count);
                entry.put("collection_duration_ms", duration);
                long[] previousValues = previous.get(name);
                if (previousValues != null) {
                    entry.put("delta_count", delta(count, previousValues[0]));
                    entry.put("delta_duration_ms", delta(duration, previousValues[1]));
                }
                previous.put(name, new long[]{count, duration});
                Long lastDuration = lastDurationMs(bean);
                if (lastDuration != null) {
                    entry.put("last_duration_ms", lastDuration);
                    if (lastDuration > LONG_EVENT_THRESHOLD_MS) {
                        longEvents++;
                        long now = clock.getAsLong();
                        lastLongEventAtMs = now;
                        entry.put("long_event", true);
                    }
                }
                collectors.add(entry);
            }
            if (collectors.isEmpty()) {
                return Availability.unavailable("no_gc_beans");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", true);
            out.put("long_event_threshold_ms", LONG_EVENT_THRESHOLD_MS);
            out.put("long_events", longEvents);
            if (lastLongEventAtMs != null) {
                out.put("last_long_event_at_ms", lastLongEventAtMs);
            }
            out.put("collectors", collectors);
            return out;
        } catch (RuntimeException | LinkageError e) {
            return Availability.unavailable("gc_metrics_unavailable");
        }
    }

    /** Non-negative difference; counter resets and clock anomalies yield zero. */
    public static long delta(long current, long previous) {
        return current > previous ? current - previous : 0L;
    }

    /** Last GC duration in ms, or null when the JDK does not expose it. */
    public static Long lastDurationMs(GarbageCollectorMXBean bean) {
        if (bean == null) {
            return null;
        }
        try {
            Class<?> extended = Class.forName("com.sun.management.GarbageCollectorMXBean");
            Method accessor;
            try {
                // The proxy's own method avoids JDK module-access restrictions.
                accessor = bean.getClass().getMethod("getLastGcInfo");
            } catch (NoSuchMethodException fallback) {
                accessor = extended.getMethod("getLastGcInfo");
            }
            accessor.trySetAccessible();
            Object info = accessor.invoke(bean);
            if (info == null) {
                return null;
            }
            Object duration;
            try {
                Class<?> gcInfo = Class.forName("com.sun.management.GcInfo");
                Method durationAccessor = gcInfo.isInstance(info)
                        ? gcInfo.getMethod("getDuration")
                        : info.getClass().getMethod("getDuration");
                durationAccessor.trySetAccessible();
                duration = durationAccessor.invoke(info);
            } catch (ReflectiveOperationException | LinkageError e) {
                duration = info.getClass().getMethod("getDuration").invoke(info);
            }
            if (duration instanceof Number number) {
                long ms = number.longValue();
                return ms >= 0L ? ms : null;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
        return null;
    }
}
