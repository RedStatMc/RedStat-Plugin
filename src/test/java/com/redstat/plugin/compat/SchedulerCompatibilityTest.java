package com.redstat.plugin.compat;

import com.redstat.plugin.scheduler.Scheduler;
import com.redstat.plugin.scheduler.SchedulerFactory;
import com.redstat.plugin.testutil.PluginFakes;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Scheduler detection and the compatibility snapshot on the test classpath. */
class SchedulerCompatibilityTest {

    private Plugin plugin;

    @BeforeEach
    void setUp() {
        SchedulerFactory.resetForTests();
        plugin = PluginFakes.plugin(new YamlConfiguration(), Path.of("build"), null);
    }

    @Test
    void detectReturnsNonNullSchedulerExposingTheContractMethods() throws Exception {
        Scheduler scheduler = SchedulerFactory.detect(plugin);
        assertNotNull(scheduler);

        Set<String> contract = Arrays.stream(Scheduler.class.getDeclaredMethods())
                .map(Method::getName)
                .collect(Collectors.toSet());
        assertEquals(Set.of("runAsync", "runTimerAsync", "runOnRegion", "isFolia"), contract);

        for (Method method : Scheduler.class.getDeclaredMethods()) {
            assertNotNull(scheduler.getClass().getMethod(method.getName(), method.getParameterTypes()),
                    "scheduler is missing " + method.getName());
        }
    }

    @Test
    void foliaIsFalseWithoutTheMarkerOnTheTestClasspath() {
        assertThrows(ClassNotFoundException.class, () ->
                Class.forName("io.papermc.paper.threadedregions.RegionizedServer"));

        assertFalse(SchedulerFactory.isFolia());
        assertFalse(SchedulerFactory.detect(plugin).isFolia());
    }

    @Test
    void environmentReportMatchesDetectionAndIsSafeToLog() {
        CompatibilityReport report = CompatibilityReport.fromBukkitVersion("1.21.4-R0.1-SNAPSHOT");
        String summary = report.summary();

        assertEquals("1.21.4", report.minecraftVersion());
        assertEquals(SchedulerFactory.isFolia(), report.isFolia());
        assertTrue(report.supported());
        assertTrue(summary.contains(report.javaVersion()));
        assertTrue(summary.contains("minecraft=1.21.4"));
        assertTrue(summary.contains("folia=" + report.isFolia()));
        assertFalse(summary.contains("api.key"));
        assertFalse(summary.contains("X-API-Key"));
        assertFalse(summary.contains("sk-supersecret-0123456789"));
    }
}
