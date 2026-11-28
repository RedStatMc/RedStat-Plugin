package com.redstat.plugin.performance;

import com.redstat.plugin.logging.WarningLogger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.BlockState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Loaded chunk and block-entity counts. Opt-in (advanced plus the chunk
 * toggle), bounded to a fixed number of chunks per world and scheduled off the
 * tick thread. On Folia these cross-region reads are skipped and reported as
 * unavailable rather than performed from the wrong thread.
 */
public final class ChunkMetricsCollector {

    public static final int DEFAULT_MAX_CHUNKS_PER_WORLD = 256;
    static final int MAX_WORLDS = 32;

    private final boolean enabled;
    private final boolean advanced;
    private final boolean folia;
    private final Supplier<Collection<World>> worlds;
    private final int maxChunksPerWorld;
    private final WarningLogger warnings;

    public ChunkMetricsCollector(boolean enabled, boolean advanced, boolean folia, WarningLogger warnings) {
        this(enabled, advanced, folia, safeWorlds(), DEFAULT_MAX_CHUNKS_PER_WORLD, warnings);
    }

    /** Testable constructor; no Bukkit state is touched when collection is disabled. */
    public ChunkMetricsCollector(boolean enabled, boolean advanced, boolean folia,
                                 Supplier<Collection<World>> worlds, WarningLogger warnings) {
        this(enabled, advanced, folia, worlds, DEFAULT_MAX_CHUNKS_PER_WORLD, warnings);
    }

    public ChunkMetricsCollector(boolean enabled, boolean advanced, boolean folia,
                                 Supplier<Collection<World>> worlds, int maxChunksPerWorld,
                                 WarningLogger warnings) {
        this.enabled = enabled;
        this.advanced = advanced;
        this.folia = folia;
        this.worlds = worlds == null ? () -> List.of() : worlds;
        this.maxChunksPerWorld = Math.max(1, maxChunksPerWorld);
        this.warnings = warnings;
    }

    /** One bounded snapshot with snake_case keys. */
    public Map<String, Object> collect() {
        if (!enabled) {
            return Availability.unavailable("chunk_collection_disabled");
        }
        if (!advanced) {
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
            int worldIndex = 0;
            for (World world : source) {
                if (world == null || worldIndex++ >= MAX_WORLDS) {
                    continue;
                }
                try {
                    Chunk[] chunks = world.getLoadedChunks();
                    if (chunks == null) {
                        continue;
                    }
                    Map<String, Object> entry = new LinkedHashMap<>();
                    String name = world.getName();
                    if (name != null && !name.isBlank()) {
                        entry.put("world", name);
                    }
                    entry.put("loaded_chunks", chunks.length);
                    int sampled = Math.min(chunks.length, maxChunksPerWorld);
                    entry.put("sampled_chunks", sampled);
                    entry.put("truncated", chunks.length > sampled);
                    long blockEntities = 0;
                    for (int i = 0; i < sampled; i++) {
                        try {
                            BlockState[] states = chunks[i] == null ? null : chunks[i].getTileEntities();
                            if (states != null) {
                                blockEntities += states.length;
                            }
                        } catch (RuntimeException | LinkageError e) {
                            // A single unreadable chunk must not lose the world.
                        }
                    }
                    entry.put("block_entities", blockEntities);
                    entries.add(entry);
                } catch (RuntimeException | LinkageError e) {
                    // Skip only the unreadable world.
                }
            }
            if (entries.isEmpty()) {
                warn("performance.chunk_read_failed", "Chunk metrics could not be read");
                return Availability.unavailable("chunk_read_failed");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", true);
            out.put("worlds", entries);
            return out;
        } catch (RuntimeException | LinkageError e) {
            warn("performance.chunk_read_failed", "Chunk metrics could not be read");
            return Availability.unavailable("chunk_read_failed");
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
