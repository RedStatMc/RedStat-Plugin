package com.redstat.plugin.config;

import com.redstat.plugin.testutil.PluginFakes;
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ConfigManagerTest {

    @TempDir
    Path tempDir;

    private final AtomicInteger saves = new AtomicInteger();
    private Plugin plugin;
    private YamlConfiguration config;
    private ConfigManager manager;

    @BeforeEach
    void setUp() throws IOException {
        config = new YamlConfiguration();
        plugin = PluginFakes.plugin(config, tempDir, saves);
        manager = new ConfigManager(plugin);
        manager.load();
    }

    @Test
    void defaultsAreLoadedAndSaved() {
        assertEquals("", manager.getApiKey());
        assertTrue(manager.isCaptureIp());
        assertEquals(100, manager.getBatchSize());
        assertEquals(5, manager.getFlushIntervalSeconds());
        assertEquals(5, manager.getMaxAttempts());
        assertEquals(500L, manager.getBaseDelayMs());
        assertEquals(8, manager.getMaxSizeMb());
        assertEquals(60L, manager.getWarningRateLimitSeconds());
        assertEquals(30L, manager.getHeartbeatIntervalSeconds());
        assertFalse(manager.isDebug());
        assertEquals(1, saves.get());
    }

    @Test
    void typedGettersAndSettersWork() {
        config.set("custom.long", 9_876_543_210L);
        config.set("custom.bool", true);
        config.set("custom.string", "hello");
        config.set("custom.int", 42);

        assertEquals(9_876_543_210L, manager.getLong("custom.long"));
        assertTrue(manager.getBoolean("custom.bool"));
        assertEquals("hello", manager.getString("custom.string"));
        assertEquals(42, manager.getInt("custom.int"));

        manager.set("api.key", "abcd1234secret");
        assertEquals("abcd1234secret", manager.getApiKey());
        assertTrue(manager.getMaskedApiKey().startsWith("abcd"));
        assertFalse(manager.getMaskedApiKey().contains("secret"));
    }

    @Test
    void captureIpCanBeDisabledByConfig() {
        manager.set("capture.ip", false);
        assertFalse(manager.isCaptureIp());

        config.set("capture.ip", true);
        assertTrue(manager.isCaptureIp());
    }

    @Test
    void obsoleteApiUrlKeysAreRemovedAndNeverWrittenBack() {
        config.set("api.base-url", "https://custom.example.org");
        config.set("api.url", "https://another.example.org");

        manager.load();

        assertFalse(config.isSet("api.base-url"));
        assertFalse(config.isSet("api.url"));
        assertFalse(config.contains("api.base-url"));
    }

    @Test
    void tighteningPermissionsDoesNotThrowOnTempFile() throws IOException {
        Path file = Files.createFile(tempDir.resolve("config.yml"));
        assertDoesNotThrow(() -> ConfigManager.tightenPermissions(file));

        assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"));
        assertTrue(ConfigManager.tightenPermissions(file));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
    }
}
