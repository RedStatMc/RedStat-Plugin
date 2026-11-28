package com.redstat.plugin.performance;

import com.redstat.plugin.logging.WarningLogger;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Per-world summary collector. Runs only on the advanced opt-in and only on
 * Bukkit/Paper: reading world state from Folia's global (cross-region) thread
 * is unsafe, so those fields are reported as unavailable instead.
 */
public final class WorldMetricsCollector {

    static final int MAX_WORLDS = 64;

    private final boolean enabled;
    private final boolean folia;
    private final Supplier<Collection<World>> worlds;
    private final WarningLogger warnings;

    public WorldMetricsCollector(boolean enabled, boolean folia, WarningLogger warnings) {
        this(enabled, folia, safeWorlds(), warnings);
    }

    /** Testable constructor; the supplier is never called when collection is disabled. */
    public WorldMetricsCollector(boolean enabled, boolean folia,
                                 Supplier<Collection<World>> worlds, WarningLogger warnings) {
        this.enabled = enabled;
        this.folia = folia;
        this.worlds = worlds == null ? () -> List.of() : worlds;
        this.warnings = warnings;
    }

    /** One bounded snapshot with snake_case keys. */
    public Map<String, Object> collect() {
        if (!enabled) {
            return Availability.unavailable("advanced_collection_disabled");
        }
        if (folia) {
            return Availability.unavailable("cross_region_collection_disabled_on_folia");
        }
        try {
            Collection<World> source = worlds.get();
            if (source == null || source.isEmpty()) {
                return Availability.unavailable("no_worlds_available");
            }
            List<Map<String, Object>> entries = new ArrayList<>();
            int seen = 0;
            for (World world : source) {
                if (world == null || seen++ >= MAX_WORLDS) {
                    continue;
                }
                try {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    String name = world.getName();
                    if (name != null && !name.isBlank()) {
                        entry.put("name", name);
                    }
                    if (world.getEnvironment() != null) {
                        entry.put("environment", world.getEnvironment().name());
                    }
                    org.bukkit.Chunk[] chunks = world.getLoadedChunks();
                    if (chunks != null) {
                        entry.put("loaded_chunks", chunks.length);
                    }
                    if (!entry.isEmpty()) {
                        entries.add(entry);
                    }
                } catch (RuntimeException | LinkageError e) {
                    // One unreadable world must not lose the others.
                }
            }
            if (entries.isEmpty()) {
                warn("performance.world_read_failed", "World metrics could not be read");
                return Availability.unavailable("world_read_failed");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", true);
            out.put("world_count", entries.size());
            out.put("worlds", entries);
            return out;
        } catch (RuntimeException | LinkageError e) {
            warn("performance.world_read_failed", "World metrics could not be read");
            return Availability.unavailable("world_read_failed");
        }
    }

    private static Supplier<Collection<World>> safeWorlds() {
        return () -> {
            try {
                return new ArrayList<>(Bukkit.getWorlds());
            } catch (RuntimeException | LinkageError e) {
                return List.of();
            }
        };
    }

    private void warn(String reason, String message) {
        if (warnings != null) {
            warnings.warn(reason, message);
        }
    }
}
