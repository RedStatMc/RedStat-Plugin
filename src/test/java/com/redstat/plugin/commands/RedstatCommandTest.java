package com.redstat.plugin.commands;

import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.queue.HeartbeatQueue;
import com.redstat.plugin.scheduler.Scheduler;
import com.redstat.plugin.update.FilePluginInstaller;
import com.redstat.plugin.update.PluginJarValidator;
import com.redstat.plugin.update.ReleaseInfo;
import com.redstat.plugin.update.UpdateService;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedstatCommandTest {

    private static final String KEY = "sk_live_9f8e7d6c5b4a3210";

    @TempDir
    Path tempDir;

    private YamlConfiguration config;
    private CommandFakes.Plug plug;
    private ConfigManager manager;
    private RedstatCommand command;
    private CommandFakes.Sender sender;
    private CommandSender recipient;
    private Plugin plugin;
    private Scheduler scheduler;

    @BeforeEach
    void setUp() {
        config = new YamlConfiguration();
        plug = CommandFakes.plug(config, tempDir);
        plugin = CommandFakes.plugin(plug);
        manager = new ConfigManager(plugin);
        manager.load();

        scheduler = new Scheduler() {
            @Override
            public void runAsync(Runnable task) {
                // Tests use an inline executor so command output is deterministic.
                task.run();
            }

            @Override
            public void runTimerAsync(Runnable task, long delayTicks, long periodTicks) {
            }

            @Override
            public void runOnRegion(Runnable task) {
            }

            @Override
            public boolean isFolia() {
                return true;
            }
        };
        command = new RedstatCommand(manager, scheduler, plugin);
        sender = new CommandFakes.Sender();
        recipient = CommandFakes.sender(sender);
    }

    @Test
    void setkeyUpdatesConfigSavesAndNeverEchoesTheKey() {
        sender.permit("redstat.admin");

        assertTrue(command.onCommand(recipient, null, "redstat", new String[]{"setkey", KEY}));

        assertEquals(KEY, manager.getApiKey());
        assertTrue(plug.saves.get() >= 2, "load() then setkey's save()");
        String out = sender.text();
        assertFalse(out.contains(KEY), "full key must never be printed");
        assertTrue(out.contains(manager.getMaskedApiKey()));
    }

    @Test
    void setkeyWithShortKeyDoesNotLeakIt() {
        sender.permit("redstat.admin");

        command.onCommand(recipient, null, "redstat", new String[]{"setkey", "abc"});

        assertEquals("abc", manager.getApiKey());
        assertFalse(sender.text().contains("abc"), "short keys must be hidden entirely");
    }

    @Test
    void setkeyDeniedWithoutAdmin() {
        sender.permit("redstat.use");

        command.onCommand(recipient, null, "redstat", new String[]{"setkey", KEY});

        assertEquals("", manager.getApiKey());
        assertTrue(sender.text().contains("redstat.admin"));
        assertEquals(1, plug.saves.get(), "no save on denied path");
    }

    @Test
    void setkeyRequiresExactlyOneArgument() {
        sender.permit("redstat.admin");

        command.onCommand(recipient, null, "redstat", new String[]{"setkey"});

        assertTrue(sender.text().contains("Usage: /redstat setkey"));
        assertEquals("", manager.getApiKey());
    }

    @Test
    void statusShowsSafeSummaryAndNeverTheKey() {
        manager.set("api.key", KEY);
        manager.save();
        sender.permit("redstat.use");

        assertTrue(command.onCommand(recipient, null, "redstat", new String[]{"status"}));

        String out = sender.text();
        assertFalse(out.contains(KEY), "full key must never be printed");
        assertTrue(out.contains(manager.getMaskedApiKey()));
        assertTrue(out.contains("Folia (global region)"));
        assertTrue(out.contains("events=" + EventQueue.instance().size()));
        assertTrue(out.contains("heartbeats=" + HeartbeatQueue.instance().size()));
        assertTrue(out.contains("dropped=" + EventQueue.instance().droppedCount()));
        assertTrue(out.contains("batch-size=" + manager.getBatchSize()));
        assertTrue(out.contains("heartbeat-interval=" + manager.getHeartbeatIntervalSeconds() + "s"));
        assertTrue(out.contains("API endpoint: https://api.redstats.pro (fixed)"));
        assertFalse(out.contains("base-url="), "no configurable API URL may be advertised");
    }

    @Test
    void statusAllowedForAdminThroughImplicitUse() {
        // plugin.yml makes redstat.use a child of redstat.admin; the code also
        // checks both permissions explicitly for robustness.
        sender.permit("redstat.admin");

        command.onCommand(recipient, null, "redstat", new String[]{"status"});

        assertTrue(sender.text().contains("Redstat status:"));
    }

    @Test
    void statusDeniedWithoutPermission() {
        command.onCommand(recipient, null, "redstat", new String[]{"status"});

        assertTrue(sender.text().contains("redstat.use"));
        assertFalse(sender.text().contains("API key:"));
    }

    @Test
    void reloadReloadsConfigAndReportsSuccess() {
        sender.permit("redstat.admin");
        int savesBefore = plug.saves.get();

        assertTrue(command.onCommand(recipient, null, "redstat", new String[]{"reload"}));

        assertEquals(1, plug.reloads.get());
        assertTrue(plug.saves.get() > savesBefore);
        assertTrue(sender.text().contains("Configuration reloaded."));
    }

    @Test
    void reloadDeniedWithoutAdmin() {
        sender.permit("redstat.use");

        command.onCommand(recipient, null, "redstat", new String[]{"reload"});

        assertEquals(0, plug.reloads.get());
        assertTrue(sender.text().contains("redstat.admin"));
    }

    @Test
    void updateRequiresAdminOrDedicatedPermission() {
        sender.permit("redstat.use");

        command.onCommand(recipient, null, "redstat", new String[]{"update"});

        assertTrue(sender.text().contains("redstat.update"));
        assertFalse(sender.text().contains("Checking GitHub"));
    }

    @Test
    void updateCommandRunsTheServiceAndReportsAlreadyUpToDate() {
        sender.permit("redstat.update");
        Scheduler inlineBukkit = new Scheduler() {
            @Override
            public void runAsync(Runnable task) {
                task.run();
            }

            @Override
            public void runTimerAsync(Runnable task, long delayTicks, long periodTicks) {
            }

            @Override
            public void runOnRegion(Runnable task) {
                task.run();
            }

            @Override
            public boolean isFolia() {
                return false;
            }
        };
        RedstatCommand updateCommand = new RedstatCommand(manager, inlineBukkit, plugin, null, null,
                upToDateUpdateService());

        updateCommand.onCommand(recipient, null, "redstat", new String[]{"update"});

        String out = sender.text();
        assertTrue(out.contains("Checking GitHub Releases"));
        assertTrue(out.contains("already up to date (1.2.7)"));
        assertFalse(out.contains("setkey"));
    }

    private UpdateService upToDateUpdateService() {
        return new UpdateService("1.2.7", tempDir.resolve("redstat.jar"),
                tempDir.resolve("update"), tempDir.resolve("backups"),
                () -> new ReleaseInfo("v1.2.7", "1.2.7", null, false, false, List.of()),
                (url, destination, maxBytes) -> {
                    throw new AssertionError("up-to-date check must not download");
                },
                PluginJarValidator.redstat(), new FilePluginInstaller());
    }

    @Test
    void unknownSubcommandPrintsConciseUsage() {
        assertTrue(command.onCommand(recipient, null, "redstat", new String[]{"bogus"}));

        String out = sender.text();
        assertTrue(out.contains("Unknown subcommand: bogus"));
        assertTrue(out.contains("/redstat setkey"));
    }

    @Test
    void noArgsPrintUsage() {
        assertTrue(command.onCommand(recipient, null, "redstat", new String[0]));

        assertTrue(sender.text().contains("Redstat commands:"));
    }

    @Test
    void helpListsCommandsAndPermissions() {
        assertTrue(command.onCommand(recipient, null, "redstat", new String[]{"help"}));

        String out = sender.text();
        assertTrue(out.contains("setkey"));
        assertTrue(out.contains("status"));
        assertTrue(out.contains("update"));
        assertTrue(out.contains("redstat.update"));
        assertTrue(out.contains("restart required"));
        assertTrue(out.contains("reload"));
        assertTrue(out.contains("redstat.admin"));
        assertTrue(out.contains("redstat.use"));
    }
}
