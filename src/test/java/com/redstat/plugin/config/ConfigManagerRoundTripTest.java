package com.redstat.plugin.config;

import com.redstat.plugin.testutil.SavingPluginFake;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Additional config coverage that the foundation's {@code ConfigManagerTest}
 * cannot provide: its plugin fake only counts saves instead of writing a file.
 * Uses {@link SavingPluginFake} for a real set -> save -> reload round-trip.
 */
class ConfigManagerRoundTripTest {

    @TempDir
    Path tempDir;

    private final AtomicInteger saves = new AtomicInteger();
    private YamlConfiguration config;
    private Plugin plugin;
    private ConfigManager manager;

    @BeforeEach
    void setUp() {
        config = new YamlConfiguration();
        plugin = SavingPluginFake.plugin(config, tempDir, saves);
        manager = new ConfigManager(plugin);
        manager.load();
    }

    @Test
    void setSaveAndReloadRoundTripsThroughConfigYml() {
        Path file = tempDir.resolve("config.yml");
        assertTrue(Files.exists(file), "load() should persist config.yml");
        assertEquals(file.toAbsolutePath(), manager.configFile().toAbsolutePath());

        manager.set("api.key", "sk-abcdefghijklmnopqrstuvwxyz0123456789");
        manager.set("ingest.batch-size", 250);
        manager.set("capture.ip", false);
        manager.set("debug", true);
        manager.save();
        assertEquals(2, saves.get());

        YamlConfiguration reloaded = YamlConfiguration.loadConfiguration(file.toFile());
        assertEquals("sk-abcdefghijklmnopqrstuvwxyz0123456789", reloaded.getString("api.key"));
        assertFalse(reloaded.isSet("api.base-url"));
        assertEquals(250, reloaded.getInt("ingest.batch-size"));
        assertFalse(reloaded.getBoolean("capture.ip"));
        assertTrue(reloaded.getBoolean("debug"));

        ConfigManager reloadedManager = new ConfigManager(
                SavingPluginFake.plugin(reloaded, tempDir, null));
        assertEquals("sk-abcdefghijklmnopqrstuvwxyz0123456789", reloadedManager.getApiKey());
        assertEquals(250, reloadedManager.getBatchSize());
        assertFalse(reloadedManager.isCaptureIp());
        assertTrue(reloadedManager.isDebug());
    }

    @Test
    void obsoleteApiUrlIsRemovedFromAnExistingConfigFile() throws IOException {
        Path file = tempDir.resolve("config.yml");
        YamlConfiguration old = new YamlConfiguration();
        old.set("api.base-url", "https://old.example.org");
        old.set("api.key", "sk-existing");
        old.save(file.toFile());

        ConfigManager migrating = new ConfigManager(
                SavingPluginFake.plugin(old, tempDir, null));
        migrating.load();

        YamlConfiguration cleaned = YamlConfiguration.loadConfiguration(file.toFile());
        assertFalse(cleaned.isSet("api.base-url"));
        assertEquals("sk-existing", cleaned.getString("api.key"),
                "unrelated user configuration must survive migration");
    }

    @Test
    void maskedApiKeyNeverReturnsTheFullKey() {
        String key = "sk-abcdefghijklmnopqrstuvwxyz0123456789";
        manager.set("api.key", key);

        String masked = manager.getMaskedApiKey();

        assertEquals("sk-a********", masked);
        assertNotEquals(key, masked);
        assertFalse(masked.contains(key));
        assertFalse(masked.contains(key.substring(4)));
        assertTrue(masked.length() < key.length());
        assertFalse(masked.contains("0123456789"));

        manager.set("api.key", "");
        assertEquals("<unset>", manager.getMaskedApiKey());
        manager.set("api.key", null);
        assertEquals("<unset>", manager.getMaskedApiKey());

        // Short keys must never be echoed even partially.
        manager.set("api.key", "abc");
        assertEquals("********", manager.getMaskedApiKey());
        assertFalse(manager.getMaskedApiKey().contains("abc"));
    }

    @Test
    void defaultsPersistAndNamedGettersUseThem() throws IOException {
        Path file = tempDir.resolve("config.yml");
        YamlConfiguration reloaded = YamlConfiguration.loadConfiguration(file.toFile());
        ConfigManager fromDisk = new ConfigManager(
                SavingPluginFake.plugin(reloaded, tempDir, null));

        assertEquals("", fromDisk.getApiKey());
        assertTrue(fromDisk.isCaptureIp());
        assertEquals(100, fromDisk.getBatchSize());
        assertEquals(5, fromDisk.getFlushIntervalSeconds());
        assertEquals(5, fromDisk.getMaxAttempts());
        assertEquals(500L, fromDisk.getBaseDelayMs());
        assertEquals(8, fromDisk.getMaxSizeMb());
        assertEquals(60L, fromDisk.getWarningRateLimitSeconds());
        assertEquals(30L, fromDisk.getHeartbeatIntervalSeconds());
        assertFalse(fromDisk.isDebug());

        assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
    }
}
