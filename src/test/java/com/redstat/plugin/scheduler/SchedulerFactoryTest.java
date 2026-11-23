package com.redstat.plugin.scheduler;

import com.redstat.plugin.testutil.PluginFakes;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class SchedulerFactoryTest {

    @BeforeEach
    void setUp() {
        SchedulerFactory.resetForTests();
    }

    @Test
    void withoutFoliaOnClasspathReturnsBukkitScheduler() {
        Plugin plugin = PluginFakes.plugin(new YamlConfiguration(), Path.of("build"), null);

        Scheduler scheduler = SchedulerFactory.detect(plugin);

        assertInstanceOf(BukkitScheduler.class, scheduler);
        assertFalse(scheduler.isFolia());
        assertFalse(SchedulerFactory.isFolia());
    }
}
