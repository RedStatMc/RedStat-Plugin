package com.redstat.plugin.performance;

import com.redstat.plugin.logging.WarningLogger;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Ambient;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Monster;
import org.bukkit.entity.NPC;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.bukkit.entity.WaterMob;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Entity breakdown collector: hostiles, passive mobs, villagers, items, XP
 * orbs and projectiles. Opt-in (advanced plus the entity toggle) and bounded:
 * at most {@value #DEFAULT_MAX_ENTITIES} entities are categorized per pass,
 * scheduled off the tick thread via {@code Scheduler}. On Folia the pass is
 * skipped entirely — cross-region entity iteration from a global thread is
 * unsafe and no per-entity values are guessed.
 */
public final class EntityMetricsCollector {

    public static final int DEFAULT_MAX_ENTITIES = 2_000;
    static final int MAX_WORLDS = 32;

    private final boolean enabled;
    private final boolean advanced;
    private final boolean folia;
    private final Supplier<Collection<World>> worlds;
    private final int maxEntities;
    private final WarningLogger warnings;

    public EntityMetricsCollector(boolean enabled, boolean advanced, boolean folia, WarningLogger warnings) {
        this(enabled, advanced, folia, safeWorlds(), DEFAULT_MAX_ENTITIES, warnings);
    }

    /** Testable constructor; no Bukkit state is touched when collection is disabled. */
    public EntityMetricsCollector(boolean enabled, boolean advanced, boolean folia,
                                  Supplier<Collection<World>> worlds, WarningLogger warnings) {
        this(enabled, advanced, folia, worlds, DEFAULT_MAX_ENTITIES, warnings);
    }

    public EntityMetricsCollector(boolean enabled, boolean advanced, boolean folia,
                                  Supplier<Collection<World>> worlds, int maxEntities, WarningLogger warnings) {
        this.enabled = enabled;
        this.advanced = advanced;
        this.folia = folia;
        this.worlds = worlds == null ? () -> List.of() : worlds;
        this.maxEntities = Math.max(1, maxEntities);
        this.warnings = warnings;
    }

    /** One bounded snapshot with snake_case keys. */
    public Map<String, Object> collect() {
        if (!enabled) {
            return Availability.unavailable("entity_collection_disabled");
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
            Map<String, Integer> categories = new LinkedHashMap<>();
            int total = 0;
            int sampled = 0;
            boolean truncated = false;
            int worldIndex = 0;
            outer:
            for (World world : source) {
                if (world == null || worldIndex++ >= MAX_WORLDS) {
                    continue;
                }
                List<Entity> entities;
                try {
                    entities = world.getEntities();
                } catch (RuntimeException | LinkageError e) {
                    continue;
                }
                if (entities == null) {
                    continue;
                }
                total += entities.size();
                for (Entity entity : entities) {
                    if (sampled >= maxEntities) {
                        truncated = true;
                        break outer;
                    }
                    sampled++;
                    String category = categorize(entity);
                    categories.merge(category, 1, Integer::sum);
                }
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", true);
            out.put("total_entities", total);
            out.put("sample_size", sampled);
            out.put("truncated", truncated);
            out.put("categories", categories);
            return out;
        } catch (RuntimeException | LinkageError e) {
            if (warnings != null) {
                warnings.warn("performance.entity_read_failed", "Entity metrics could not be read");
            }
            return Availability.unavailable("entity_read_failed");
        }
    }

    /**
     * Broad entity class only: no names, UUIDs, locations or other identity
     * fields ever enter the payload. Order matters (e.g. villagers are also
     * NPCs and passive creatures).
     */
    public static String categorize(Entity entity) {
        if (entity == null) {
            return "other";
        }
        if (entity instanceof Player) {
            return "player";
        }
        if (entity instanceof Villager) {
            return "villager";
        }
        if (entity instanceof ExperienceOrb) {
            return "experience_orb";
        }
        if (entity instanceof Item) {
            return "item";
        }
        if (entity instanceof Projectile) {
            return "projectile";
        }
        if (entity instanceof Monster) {
            return "hostile";
        }
        if (entity instanceof Animals || entity instanceof Ambient || entity instanceof WaterMob) {
            return "passive";
        }
        if (entity instanceof NPC) {
            return "npc";
        }
        return "other";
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
}
