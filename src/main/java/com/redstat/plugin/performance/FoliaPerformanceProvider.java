package com.redstat.plugin.performance;

import org.bukkit.Bukkit;
import org.bukkit.Location;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Folia tick provider. Folia has no server-wide tick loop, so this provider
 * only reports region TPS obtained reflectively from
 * {@code Server#getRegionTPS(Location)} (or a no-argument variant on builds
 * that expose one). Global TPS/MSPT fields are deliberately left empty: no
 * region value is ever averaged into a fabricated global number.
 *
 * <p>The default location source is empty. Region-safe operation means this
 * provider never reads entity or world state from an async/global thread; a
 * host that owns safe region coordinates can supply {@link Location} values
 * explicitly through the testable constructor.
 */
public final class FoliaPerformanceProvider implements PerformanceProvider {

    private final Object server;
    private final Supplier<Collection<Location>> locations;
    private final Method locatedMethod;
    private final Method plainMethod;

    /** Production constructor: no tick-thread state is read. */
    public FoliaPerformanceProvider() {
        this(safeServer(), Collections::emptyList);
    }

    /** Testable constructor; {@code server} may be a fake object exposing getRegionTPS. */
    public FoliaPerformanceProvider(Object server, Supplier<Collection<Location>> locations) {
        this.server = server;
        this.locations = locations == null ? Collections::emptyList : locations;
        this.locatedMethod = findMethod(server, "getRegionTPS", Location.class);
        this.plainMethod = findMethod(server, "getRegionTPS");
    }

    @Override
    public String platform() {
        return "folia";
    }

    @Override
    public TickReading read() {
        Map<String, Double> regions = new LinkedHashMap<>();
        if (locatedMethod != null) {
            Collection<Location> supplied;
            try {
                supplied = locations.get();
            } catch (RuntimeException | LinkageError e) {
                supplied = null;
            }
            if (supplied != null) {
                for (Location location : supplied) {
                    if (location == null) {
                        continue;
                    }
                    try {
                        Object value = locatedMethod.invoke(server, location);
                        regions.putAll(namedValues(value, regionKey(location)));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        // One bad region must not lose the others.
                    }
                }
            }
        }
        if (regions.isEmpty() && plainMethod != null) {
            try {
                regions.putAll(namedValues(plainMethod.invoke(server), null));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // Unsupported build: report the fields as unavailable.
            }
        }
        if (regions.isEmpty()) {
            return TickReading.unavailable("region_tps_unavailable");
        }
        // No global tps array, no global average tick time: Folia has neither.
        return new TickReading(new double[0], new double[0], null, regions, null);
    }

    /** Converts common getRegionTPS return shapes to stable, key-free names. */
    public static Map<String, Double> namedValues(Object value, String fallbackKey) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (value instanceof Number number) {
            double parsed = number.doubleValue();
            if (Double.isFinite(parsed) && parsed >= 0d) {
                result.put(fallbackKey == null ? "region" : fallbackKey, parsed);
            }
            return result;
        }
        if (value instanceof Map<?, ?> map) {
            int index = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Double parsed = numberValue(entry.getValue());
                if (parsed == null) {
                    continue;
                }
                String key = entry.getKey() == null ? "region_" + index : String.valueOf(entry.getKey());
                result.put(sanitizeKey(key), parsed);
                index++;
            }
            return result;
        }
        if (value instanceof double[] values) {
            for (int i = 0; i < values.length; i++) {
                if (Double.isFinite(values[i]) && values[i] >= 0d) {
                    result.put("region_" + i, values[i]);
                }
            }
            return result;
        }
        if (value instanceof long[] values) {
            for (int i = 0; i < values.length; i++) {
                if (values[i] >= 0L) {
                    result.put("region_" + i, (double) values[i]);
                }
            }
            return result;
        }
        if (value instanceof Iterable<?> values) {
            int index = 0;
            for (Object item : values) {
                Double parsed = numberValue(item);
                if (parsed != null) {
                    result.put("region_" + index, parsed);
                    index++;
                }
            }
            return result;
        }
        if (value instanceof Object[] values) {
            int index = 0;
            for (Object item : values) {
                Double parsed = numberValue(item);
                if (parsed != null) {
                    result.put("region_" + index, parsed);
                    index++;
                }
            }
        }
        return result;
    }

    private static Double numberValue(Object value) {
        if (value instanceof Number number) {
            double parsed = number.doubleValue();
            return Double.isFinite(parsed) && parsed >= 0d ? parsed : null;
        }
        return null;
    }

    /** World name plus chunk coordinates: never a player name, UUID or IP. */
    private static String regionKey(Location location) {
        String world = "unknown";
        try {
            if (location.getWorld() != null) {
                world = location.getWorld().getName();
            }
        } catch (RuntimeException ignored) {
            // Keep the coordinate-only key.
        }
        int chunkX = location.getBlockX() >> 4;
        int chunkZ = location.getBlockZ() >> 4;
        return sanitizeKey(world) + "@" + chunkX + "," + chunkZ;
    }

    private static String sanitizeKey(String raw) {
        String key = raw == null ? "unknown" : raw.replaceAll("[^A-Za-z0-9._@,-]", "_");
        return key.isEmpty() ? "unknown" : key.substring(0, Math.min(80, key.length()));
    }

    private static Object safeServer() {
        try {
            return Bukkit.getServer();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static Method findMethod(Object target, String name, Class<?>... parameters) {
        if (target == null) {
            return null;
        }
        for (Class<?> type : hierarchy(target.getClass())) {
            for (Method method : type.getMethods()) {
                if (matches(method, name, parameters)) {
                    return method;
                }
            }
            for (Method method : type.getDeclaredMethods()) {
                if (matches(method, name, parameters)) {
                    return method;
                }
            }
        }
        return null;
    }

    private static boolean matches(Method method, String name, Class<?>... parameters) {
        if (!method.getName().equals(name) || method.getParameterCount() != parameters.length) {
            return false;
        }
        Class<?>[] actual = method.getParameterTypes();
        for (int i = 0; i < actual.length; i++) {
            if (!actual[i].isAssignableFrom(parameters[i])) {
                return false;
            }
        }
        return true;
    }

    private static List<Class<?>> hierarchy(Class<?> type) {
        List<Class<?>> classes = new ArrayList<>();
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            classes.add(current);
        }
        for (Class<?> current : type.getInterfaces()) {
            classes.add(current);
        }
        return classes;
    }
}
