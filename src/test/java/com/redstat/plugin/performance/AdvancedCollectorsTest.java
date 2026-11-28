package com.redstat.plugin.performance;

import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Villager;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvancedCollectorsTest {

    @Test
    void entityCategorizationUsesOnlyEntityTypes() {
        assertEquals("player", EntityMetricsCollector.categorize(entity(Player.class)));
        assertEquals("villager", EntityMetricsCollector.categorize(entity(Villager.class)));
        assertEquals("experience_orb", EntityMetricsCollector.categorize(entity(ExperienceOrb.class)));
        assertEquals("item", EntityMetricsCollector.categorize(entity(Item.class)));
        assertEquals("projectile", EntityMetricsCollector.categorize(entity(Projectile.class)));
        assertEquals("hostile", EntityMetricsCollector.categorize(entity(Monster.class)));
        assertEquals("other", EntityMetricsCollector.categorize(null));
    }

    @Test
    void disabledAndFoliaCollectorsNeverTouchWorldState() {
        AtomicInteger calls = new AtomicInteger();
        Supplier<Collection<World>> forbidden = () -> {
            calls.incrementAndGet();
            throw new AssertionError("Bukkit world state must not be read");
        };

        WorldMetricsCollector world = new WorldMetricsCollector(false, false, forbidden, null);
        EntityMetricsCollector entities = new EntityMetricsCollector(false, true, false, forbidden, null);
        ChunkMetricsCollector chunks = new ChunkMetricsCollector(false, true, false, forbidden, null);

        assertFalse(Availability.isAvailable(world.collect()));
        assertFalse(Availability.isAvailable(entities.collect()));
        assertFalse(Availability.isAvailable(chunks.collect()));
        assertEquals("advanced_collection_disabled", world.collect().get("reason"));
        assertEquals("entity_collection_disabled", entities.collect().get("reason"));
        assertEquals("chunk_collection_disabled", chunks.collect().get("reason"));

        WorldMetricsCollector foliaWorld = new WorldMetricsCollector(true, true, forbidden, null);
        EntityMetricsCollector foliaEntities = new EntityMetricsCollector(true, true, true, forbidden, null);
        ChunkMetricsCollector foliaChunks = new ChunkMetricsCollector(true, true, true, forbidden, null);

        assertEquals("cross_region_collection_disabled_on_folia", foliaWorld.collect().get("reason"));
        assertEquals("cross_region_collection_disabled_on_folia", foliaEntities.collect().get("reason"));
        assertEquals("cross_region_collection_disabled_on_folia", foliaChunks.collect().get("reason"));
        assertEquals(0, calls.get(), "no Bukkit state may be read by disabled or Folia collectors");
    }

    @Test
    void advancedFlagGatesOptionalSections() {
        AtomicInteger calls = new AtomicInteger();
        Supplier<Collection<World>> forbidden = () -> {
            calls.incrementAndGet();
            return List.of();
        };

        Map<String, Object> entities = new EntityMetricsCollector(true, false, false, forbidden, null).collect();
        Map<String, Object> chunks = new ChunkMetricsCollector(true, false, false, forbidden, null).collect();

        assertEquals("advanced_collection_disabled", entities.get("reason"));
        assertEquals("advanced_collection_disabled", chunks.get("reason"));
        assertEquals(0, calls.get());
    }

    @Test
    void collectorSourceHasBoundedWorkAndNoTickThreadScheduling() throws IOException {
        for (String name : List.of("WorldMetricsCollector.java", "EntityMetricsCollector.java",
                "ChunkMetricsCollector.java")) {
            String source = Files.readString(Path.of("src", "main", "java", "com", "redstat",
                    "plugin", "performance", name));
            assertFalse(source.contains("org.bukkit.scheduler"), name + " must use Scheduler only");
            assertFalse(source.contains("runTaskTimer"), name + " must not own a timer");
            assertFalse(source.contains("Thread.sleep"), name + " must never block a tick thread");
        }
        String entity = Files.readString(Path.of("src", "main", "java", "com", "redstat",
                "plugin", "performance", "EntityMetricsCollector.java"));
        assertTrue(entity.contains("maxEntities"));
        assertTrue(entity.contains("instanceof Villager"));
        assertTrue(entity.contains("instanceof ExperienceOrb"));
        assertThrows(IllegalArgumentException.class, () -> new TickSampler(0));
    }

    private static Entity entity(Class<?> type) {
        return (Entity) Proxy.newProxyInstance(Entity.class.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> type.getSimpleName();
                    default -> null;
                });
    }
}
