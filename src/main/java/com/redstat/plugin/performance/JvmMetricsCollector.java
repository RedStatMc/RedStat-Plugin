package com.redstat.plugin.performance;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.RuntimeMXBean;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JVM/resource metrics from standard {@code ManagementFactory} beans.
 *
 * <p>Process CPU and system CPU are separate fields and are omitted (null)
 * when the runtime does not expose them. No value is estimated from another
 * metric. The returned map uses the payload's snake_case keys directly.
 */
public final class JvmMetricsCollector {

    private final MemoryMXBean memory;
    private final List<MemoryPoolMXBean> pools;
    private final OperatingSystemMXBean operatingSystem;
    private final RuntimeMXBean runtime;

    public JvmMetricsCollector() {
        this(ManagementFactory.getMemoryMXBean(), ManagementFactory.getMemoryPoolMXBeans(),
                ManagementFactory.getOperatingSystemMXBean(), ManagementFactory.getRuntimeMXBean());
    }

    /** Testable constructor; every argument may be null (fields are then omitted). */
    public JvmMetricsCollector(MemoryMXBean memory, List<MemoryPoolMXBean> pools,
                               OperatingSystemMXBean operatingSystem, RuntimeMXBean runtime) {
        this.memory = memory;
        this.pools = pools == null ? List.of() : List.copyOf(pools);
        this.operatingSystem = operatingSystem;
        this.runtime = runtime;
    }

    /** Collects one snapshot; never throws and never logs secrets or player data. */
    public Map<String, Object> collect() {
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            if (memory != null) {
                MemoryUsage heap = memory.getHeapMemoryUsage();
                if (heap != null) {
                    putLong(out, "heap_used_bytes", heap.getUsed());
                    putLong(out, "heap_committed_bytes", heap.getCommitted());
                    putLong(out, "heap_max_bytes", heap.getMax());
                    if (heap.getMax() > 0L) {
                        long free = Math.max(0L, heap.getMax() - heap.getUsed());
                        putLong(out, "heap_free_bytes", free);
                        double utilization = heap.getUsed() * 100.0d / heap.getMax();
                        if (Double.isFinite(utilization) && utilization >= 0d) {
                            out.put("heap_utilization_percent", utilization);
                        }
                    }
                }
                MemoryUsage nonHeap = memory.getNonHeapMemoryUsage();
                if (nonHeap != null) {
                    putLong(out, "non_heap_used_bytes", nonHeap.getUsed());
                    putLong(out, "non_heap_committed_bytes", nonHeap.getCommitted());
                    putLong(out, "non_heap_max_bytes", nonHeap.getMax());
                }
            }
            for (MemoryPoolMXBean pool : pools) {
                if (pool == null || pool.getName() == null) {
                    continue;
                }
                String name = pool.getName().toLowerCase(java.util.Locale.ROOT);
                MemoryUsage usage = pool.getUsage();
                if (usage == null) {
                    continue;
                }
                if (name.contains("metaspace")) {
                    putLong(out, "metaspace_used_bytes", usage.getUsed());
                    putLong(out, "metaspace_committed_bytes", usage.getCommitted());
                } else if (name.contains("compressed class")) {
                    putLong(out, "compressed_class_used_bytes", usage.getUsed());
                    putLong(out, "compressed_class_committed_bytes", usage.getCommitted());
                }
            }
            if (operatingSystem != null) {
                Double processLoad = cpuLoad(operatingSystem, "getProcessCpuLoad");
                if (processLoad != null) {
                    out.put("process_cpu_load_percent", processLoad * 100.0d);
                }
                Double systemLoad = cpuLoad(operatingSystem, "getSystemCpuLoad", "getCpuLoad");
                if (systemLoad != null) {
                    out.put("system_cpu_load_percent", systemLoad * 100.0d);
                }
                Long processTime = processCpuTimeNs(operatingSystem);
                if (processTime != null) {
                    putLong(out, "process_cpu_time_ns", processTime);
                }
                int processors = operatingSystem.getAvailableProcessors();
                if (processors > 0) {
                    out.put("processors", processors);
                }
            }
            if (runtime != null) {
                long uptime = runtime.getUptime();
                if (uptime >= 0L) {
                    out.put("uptime_seconds", uptime / 1000.0d);
                }
            }
            putText(out, "java_version", System.getProperty("java.version"));
            putText(out, "java_vendor", System.getProperty("java.vendor"));
            if (out.isEmpty()) {
                return Availability.unavailable("jvm_metrics_unavailable");
            }
            out.put("available", true);
            return out;
        } catch (RuntimeException | LinkageError e) {
            return Availability.unavailable("jvm_metrics_unavailable");
        }
    }

    /**
     * Reflective CPU load read. Values outside the documented 0..1 range (NaN
     * for "unsupported" on several JDKs) are returned as null, never guessed.
     */
    public static Double cpuLoad(OperatingSystemMXBean bean, String... methodNames) {
        if (bean == null || methodNames == null) {
            return null;
        }
        for (String name : methodNames) {
            try {
                Method method;
                try {
                    method = OperatingSystemMXBean.class.getMethod(name);
                } catch (NoSuchMethodException baseMissing) {
                    // getSystemCpuLoad/getCpuLoad live on the JDK-specific
                    // com.sun.management bean, not the java.lang.management one.
                    method = bean.getClass().getMethod(name);
                }
                Object value = method.invoke(bean);
                if (value instanceof Number number) {
                    double load = number.doubleValue();
                    if (Double.isFinite(load) && load >= 0d && load <= 1.000001d) {
                        return load;
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // Unsupported on this JDK: try the next accessor.
            }
        }
        return null;
    }

    /** Optional process CPU time; null when the extended MXBean is unavailable. */
    public static Long processCpuTimeNs(OperatingSystemMXBean bean) {
        if (bean == null) {
            return null;
        }
        try {
            Class<?> extended = Class.forName("com.sun.management.OperatingSystemMXBean");
            if (!extended.isInstance(bean)) {
                return null;
            }
            Object value = extended.getMethod("getProcessCpuTime").invoke(bean);
            if (value instanceof Number number) {
                long nanos = number.longValue();
                return nanos >= 0L ? nanos : null;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
        return null;
    }

    private static void putLong(Map<String, Object> map, String key, long value) {
        if (value >= 0L) {
            map.put(key, value);
        }
    }

    private static void putText(Map<String, Object> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value);
        }
    }
}
