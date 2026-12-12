package com.redstat.plugin;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies the additive command/permission sections and that foundation fields survived. */
class PluginYmlTest {

    @Test
    void pluginYmlStillParsesWithAdditiveSections() throws Exception {
        Path yml = Path.of("src", "main", "resources", "plugin.yml");
        YamlConfiguration parsed = new YamlConfiguration();
        parsed.loadFromString(Files.readString(yml));

        // Foundation fields must remain untouched.
        assertEquals("Redstat", parsed.getString("name"));
        assertEquals("com.redstat.plugin.RedstatPlugin", parsed.getString("main"));
        assertTrue(parsed.getBoolean("folia-supported"));
        assertEquals("1.21", parsed.getString("api-version"));
        assertEquals("RedStatMc", parsed.getString("author"));

        // Agent C additions.
        assertTrue(parsed.contains("commands.redstat"));
        assertTrue(parsed.getString("commands.redstat.description", "").length() > 0);
        assertTrue(parsed.getString("commands.redstat.usage", "").contains("status"));
        assertTrue(parsed.getString("commands.redstat.usage", "").contains("update"));

        assertTrue(parsed.contains("permissions.redstat.admin"));
        assertEquals("op", parsed.getString("permissions.redstat.admin.default"));
        assertTrue(parsed.getBoolean("permissions.redstat.admin.children.redstat.use"));
        assertTrue(parsed.getBoolean("permissions.redstat.admin.children.redstat.update"));

        assertTrue(parsed.contains("permissions.redstat.update"));
        assertEquals("op", parsed.getString("permissions.redstat.update.default"));

        assertTrue(parsed.contains("permissions.redstat.use"));
        assertTrue(parsed.getBoolean("permissions.redstat.use.default"));
    }
}
