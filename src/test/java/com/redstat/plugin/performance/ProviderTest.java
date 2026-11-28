package com.redstat.plugin.performance;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderTest {

    @Test
    void paperExtractsAllTpsWindowsAndConvertsNanoseconds() {
        PaperPerformanceProvider provider = new PaperPerformanceProvider(() ->
                new PaperPerformanceProvider.RawTicks(
                        new double[]{20d, 19.5d, 18d},
                        new long[]{50_000_000L, 100_000_000L, 0L},
                        12.5d));

        TickReading reading = provider.read();

        assertEquals("paper", provider.platform());
        assertEquals(20d, reading.tpsOneMinute(), 1e-9);
        assertEquals(19.5d, reading.tpsFiveMinutes(), 1e-9);
        assertEquals(18d, reading.tpsFifteenMinutes(), 1e-9);
        assertArrayEquals(new double[]{50d, 100d}, reading.tickTimesMs(), 1e-9);
        assertEquals(12.5d, reading.averageTickTimeMs(), 1e-9);
        assertTrue(reading.available());
        assertTrue(reading.hasGlobal());
        assertTrue(reading.regionTps().isEmpty());
    }

    @Test
    void paperDropsInvalidValuesAndReportsUnavailable() {
        TickReading partial = PaperPerformanceProvider.fromRaw(
                new PaperPerformanceProvider.RawTicks(
                        new double[]{Double.NaN, -1d, 17d},
                        new long[]{25_000_000L, -5L},
                        Double.NaN));
        assertEquals(17d, partial.tpsOneMinute(), 1e-9);
        assertArrayEquals(new double[]{25d}, partial.tickTimesMs(), 1e-9);
        assertNull(partial.averageTickTimeMs());

        TickReading empty = PaperPerformanceProvider.fromRaw(
                new PaperPerformanceProvider.RawTicks(null, null, null));
        assertFalse(empty.available());
        assertEquals("bukkit_tick_api_unavailable", empty.unavailableReason());
        assertNull(empty.tpsOneMinute());
        TickReading failed = new PaperPerformanceProvider(() -> {
            throw new IllegalStateException("no server");
        }).read();
        assertFalse(failed.available());
        assertEquals("bukkit_tick_api_unavailable", failed.unavailableReason());
    }

    @Test
    void foliaReportsRegionTpsOnlyNeverAGlobalValue() {
        Object server = new Object() {
            @SuppressWarnings("unused")
            public double getRegionTPS(Location location) {
                return 42.5d;
            }
        };
        FoliaPerformanceProvider provider = new FoliaPerformanceProvider(
                server, () -> List.of(new Location(null, 20d, 64d, 30d)));

        TickReading reading = provider.read();

        assertEquals("folia", provider.platform());
        assertTrue(reading.available());
        assertEquals(42.5d, reading.regionTps().get("unknown@1,1"), 1e-9);
        assertNull(reading.tpsOneMinute());
        assertNull(reading.tpsFiveMinutes());
        assertNull(reading.tpsFifteenMinutes());
        assertNull(reading.averageTickTimeMs());
        assertFalse(reading.hasGlobal());
    }

    @Test
    void foliaSupportsNoArgRegionMapsAndGracefulUnavailability() {
        Object server = new Object() {
            @SuppressWarnings("unused")
            public Map<String, Double> getRegionTPS() {
                return Map.of("spawn", 30d, "bad", -1d);
            }
        };
        TickReading mapped = new FoliaPerformanceProvider(server, List::of).read();
        assertEquals(30d, mapped.regionTps().get("spawn"), 1e-9);
        assertFalse(mapped.regionTps().containsKey("bad"));
        assertFalse(mapped.hasGlobal());

        TickReading missing = new FoliaPerformanceProvider(new Object(), List::of).read();
        assertFalse(missing.available());
        assertEquals("region_tps_unavailable", missing.unavailableReason());
        assertTrue(missing.regionTps().isEmpty());
    }

    @Test
    void providerSourceUsesTheDocumentedApisAndNoFoliaGlobalTps() throws IOException {
        String paper = Files.readString(Path.of("src", "main", "java", "com", "redstat",
                "plugin", "performance", "PaperPerformanceProvider.java"));
        assertTrue(paper.contains("Bukkit.getTPS()"));
        assertTrue(paper.contains("Bukkit.getTickTimes()"));
        assertTrue(paper.contains("Bukkit.getAverageTickTime()"));
        assertTrue(paper.contains("1_000_000"));

        String folia = Files.readString(Path.of("src", "main", "java", "com", "redstat",
                "plugin", "performance", "FoliaPerformanceProvider.java"));
        assertTrue(folia.contains("getRegionTPS"));
        assertFalse(folia.contains("Bukkit.getTPS()"));
        assertFalse(folia.contains("Bukkit.getAverageTickTime()"));
    }
}
