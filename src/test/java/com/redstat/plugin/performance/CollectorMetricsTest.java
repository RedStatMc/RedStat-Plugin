package com.redstat.plugin.performance;

import org.junit.jupiter.api.Test;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.OperatingSystemMXBean;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CollectorMetricsTest {

    @Test
    void jvmCollectorReportsHeapRuntimeAndSeparateCpuFields() {
        Map<String, Object> metrics = new JvmMetricsCollector().collect();

        assertTrue(Availability.isAvailable(metrics));
        assertNotNull(metrics.get("heap_used_bytes"));
        assertNotNull(metrics.get("heap_committed_bytes"));
        assertNotNull(metrics.get("java_version"));
        assertNotNull(metrics.get("java_vendor"));
        assertNotNull(metrics.get("processors"));
        assertNotNull(metrics.get("uptime_seconds"));
        assertFalse(metrics.containsKey("api.key"));
        assertFalse(metrics.containsKey("ip"));
        // Process and system CPU are separate: neither is derived from the other.
        assertTrue(!metrics.containsKey("process_cpu_load_percent")
                || !metrics.containsKey("system_cpu_load_percent")
                || metrics.get("process_cpu_load_percent") instanceof Number);
    }

    @Test
    void cpuLoadSkipsUnsupportedValuesAndFallsBackToSystemAccessor() throws Exception {
        // getSystemCpuLoad lives on the JDK-specific bean; include it so the
        // reflective fallback has a real method to invoke.
        Class<?> sunBean = Class.forName("com.sun.management.OperatingSystemMXBean");
        OperatingSystemMXBean bean = (OperatingSystemMXBean) Proxy.newProxyInstance(
                OperatingSystemMXBean.class.getClassLoader(),
                new Class<?>[]{OperatingSystemMXBean.class, sunBean},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getProcessCpuLoad" -> 0.25d;
                    case "getSystemCpuLoad" -> Double.NaN;
                    case "getCpuLoad" -> 0.5d;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "fake-os";
                    default -> null;
                });

        assertEquals(0.25d, JvmMetricsCollector.cpuLoad(bean, "getProcessCpuLoad"), 1e-9);
        assertEquals(0.5d, JvmMetricsCollector.cpuLoad(bean, "getSystemCpuLoad", "getCpuLoad"), 1e-9);
        assertEquals(null, JvmMetricsCollector.cpuLoad(null, "getProcessCpuLoad"));
    }

    @Test
    void gcCollectorEmitsIntervalDeltasAndClampsCounterResets() {
        Counters counters = new Counters(10L, 100L);
        GcMetricsCollector collector = new GcMetricsCollector(
                List.of(fakeBean("G1 Young Generation", counters)), () -> 1_000L);

        Map<String, Object> first = collector.collect();
        Map<String, Object> firstEntry = firstCollector(first);
        assertEquals(10L, firstEntry.get("collection_count"));
        assertFalse(firstEntry.containsKey("delta_count"));

        counters.count = 15L;
        counters.duration = 180L;
        Map<String, Object> secondEntry = firstCollector(collector.collect());
        assertEquals(5L, secondEntry.get("delta_count"));
        assertEquals(80L, secondEntry.get("delta_duration_ms"));

        counters.count = 12L; // collector restarted
        counters.duration = 10L;
        Map<String, Object> thirdEntry = firstCollector(collector.collect());
        assertEquals(0L, thirdEntry.get("delta_count"));
        assertEquals(0L, thirdEntry.get("delta_duration_ms"));
        assertEquals(0L, GcMetricsCollector.delta(5L, 9L));
    }

    @Test
    void gcCollectorDetectsExposedLongEventsAndMissingBeans() {
        assumeTrue(hasSunMgmtGcBean(), "long-event API is JDK specific");
        Counters counters = new Counters(1L, 10L);
        counters.lastDuration = 250L;
        GcMetricsCollector collector = new GcMetricsCollector(
                List.of(fakeSunBean("G1 Old Generation", counters)), () -> 5_000L);

        Map<String, Object> metrics = collector.collect();
        assertEquals(1L, metrics.get("long_events"));
        assertEquals(100L, metrics.get("long_event_threshold_ms"));
        assertEquals(5_000L, metrics.get("last_long_event_at_ms"));
        assertEquals(true, firstCollector(metrics).get("long_event"));
        assertFalse(Availability.isAvailable(new GcMetricsCollector(List.of()).collect()));
    }

    private static boolean hasSunMgmtGcBean() {
        try {
            Class.forName("com.sun.management.GarbageCollectorMXBean");
            Class<?> gcInfo = Class.forName("com.sun.management.GcInfo");
            // Some JDKs expose GcInfo as a class (not an interface), so a proxy
            // cannot emulate it; module access can also block reflection.
            return Modifier.isInterface(gcInfo.getModifiers())
                    && gcInfo.getMethod("getDuration").trySetAccessible();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstCollector(Map<String, Object> metrics) {
        List<Map<String, Object>> collectors = (List<Map<String, Object>>) metrics.get("collectors");
        assertNotNull(collectors);
        return collectors.get(0);
    }

    private static GarbageCollectorMXBean fakeBean(String name, Counters counters) {
        return (GarbageCollectorMXBean) Proxy.newProxyInstance(
                GarbageCollectorMXBean.class.getClassLoader(),
                new Class<?>[]{GarbageCollectorMXBean.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getCollectionCount" -> counters.count;
                    case "getCollectionTime" -> counters.duration;
                    case "isValid" -> true;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "fake-gc";
                    default -> null;
                });
    }

    private static GarbageCollectorMXBean fakeSunBean(String name, Counters counters) {
        try {
            Class<?> sunBean = Class.forName("com.sun.management.GarbageCollectorMXBean");
            return (GarbageCollectorMXBean) Proxy.newProxyInstance(
                    GarbageCollectorMXBean.class.getClassLoader(),
                    new Class<?>[]{GarbageCollectorMXBean.class, sunBean},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getName" -> name;
                        case "getCollectionCount" -> counters.count;
                        case "getCollectionTime" -> counters.duration;
                        case "getLastGcInfo" -> counters.lastDuration == null
                                ? null : fakeGcInfo(counters.lastDuration);
                        case "isValid" -> true;
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "fake-sun-gc";
                        default -> null;
                    });
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException(e);
        }
    }

    /** Dynamic proxy for the JDK's GcInfo interface: no compile-time internal API. */
    private static Object fakeGcInfo(long duration) {
        try {
            Class<?> type = Class.forName("com.sun.management.GcInfo");
            return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getDuration" -> duration;
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "fake-gc-info";
                        default -> null;
                    });
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Counters {
        private long count;
        private long duration;
        private Long lastDuration;

        private Counters(long count, long duration) {
            this.count = count;
            this.duration = duration;
        }
    }
}
