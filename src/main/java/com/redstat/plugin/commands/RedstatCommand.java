package com.redstat.plugin.commands;

import com.redstat.plugin.config.ApiEndpoint;
import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.ingest.IngestSender;
import com.redstat.plugin.performance.PerformanceScheduler;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.queue.HeartbeatQueue;
import com.redstat.plugin.scheduler.Scheduler;
import com.redstat.plugin.update.UpdateResult;
import com.redstat.plugin.update.UpdateService;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Implements {@code /redstat}. Every response is key-free: only the masked
 * prefix from {@link ConfigManager#getMaskedApiKey()} is ever shown.
 */
public final class RedstatCommand implements CommandExecutor {

    private static final String ADMIN = "redstat.admin";
    private static final String USE = "redstat.use";
    private static final String UPDATE = "redstat.update";
    private static final String KEY_PATH = "api.key";

    private final ConfigManager config;
    private final Scheduler scheduler;
    private final Plugin plugin;
    private final PerformanceScheduler performance;
    private final IngestSender ingestSender;
    private final UpdateService updateService;

    public RedstatCommand(ConfigManager config, Scheduler scheduler, Plugin plugin) {
        this(config, scheduler, plugin, null);
    }

    public RedstatCommand(ConfigManager config, Scheduler scheduler, Plugin plugin,
                          PerformanceScheduler performance) {
        this(config, scheduler, plugin, performance, null);
    }

    public RedstatCommand(ConfigManager config, Scheduler scheduler, Plugin plugin,
                          PerformanceScheduler performance, IngestSender ingestSender) {
        this(config, scheduler, plugin, performance, ingestSender, null);
    }

    public RedstatCommand(ConfigManager config, Scheduler scheduler, Plugin plugin,
                          PerformanceScheduler performance, IngestSender ingestSender,
                          UpdateService updateService) {
        this.config = config;
        this.scheduler = scheduler;
        this.plugin = plugin;
        this.performance = performance;
        this.ingestSender = ingestSender;
        this.updateService = updateService;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args == null || args.length == 0) {
            usage(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "setkey" -> setKey(sender, args);
            case "status" -> status(sender);
            case "performance" -> performanceStatus(sender);
            case "dump" -> dump(sender);
            case "update" -> update(sender);
            case "reload" -> reload(sender);
            case "help" -> usage(sender);
            default -> {
                sender.sendMessage("Unknown subcommand: " + args[0]);
                usage(sender);
            }
        }
        return true;
    }

    private void setKey(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage("You need the " + ADMIN + " permission to change the API key.");
            return;
        }
        if (args.length != 2 || args[1] == null || args[1].isBlank()) {
            sender.sendMessage("Usage: /redstat setkey <key>");
            return;
        }

        String key = args[1];
        config.set(KEY_PATH, key);
        config.save();

        // Never echo the full key. Short keys are hidden entirely, since even a
        // four-character "masked prefix" would then be the whole secret.
        String shown = key.length() <= 4 ? "<set>" : config.getMaskedApiKey();
        sender.sendMessage("API key updated (" + shown + "). The full key is never printed.");
    }

    private void status(CommandSender sender) {
        if (!sender.hasPermission(USE) && !sender.hasPermission(ADMIN)) {
            sender.sendMessage("You need the " + USE + " permission to view status.");
            return;
        }

        sender.sendMessage("Redstat status:");
        sender.sendMessage("  API key: " + config.getMaskedApiKey());
        sender.sendMessage("  Scheduler: " + (scheduler.isFolia() ? "Folia (global region)" : "Bukkit"));
        sender.sendMessage("  Queues: events=" + EventQueue.instance().size()
                + ", heartbeats=" + HeartbeatQueue.instance().size()
                + ", dropped=" + EventQueue.instance().droppedCount());
        sender.sendMessage("  API endpoint: " + ApiEndpoint.BASE_URL + " (fixed)");
        sender.sendMessage("  Config: batch-size=" + config.getBatchSize()
                + ", flush-interval=" + config.getFlushIntervalSeconds() + "s");
        sender.sendMessage("  Config: max-attempts=" + config.getMaxAttempts()
                + ", base-delay=" + config.getBaseDelayMs() + "ms"
                + ", buffer-max=" + config.getMaxSizeMb() + "MB");
        sender.sendMessage("  Config: heartbeat-interval=" + config.getHeartbeatIntervalSeconds() + "s"
                + ", warning-rate-limit=" + config.getWarningRateLimitSeconds() + "s"
                + ", debug=" + config.isDebug());
    }

    private void performanceStatus(CommandSender sender) {
        if (!sender.hasPermission(USE) && !sender.hasPermission(ADMIN)) {
            sender.sendMessage("You need the " + USE + " permission to view performance status.");
            return;
        }
        if (performance == null) {
            sender.sendMessage("Performance telemetry is not available yet.");
            return;
        }
        sender.sendMessage("Redstat performance:");
        sender.sendMessage("  Enabled: " + performance.enabled()
                + ", platform: " + performance.platform()
                + ", advanced: " + config.isPerformanceAdvancedEnabled());
        sender.sendMessage("  Intervals: summary=" + performance.summaryIntervalSeconds() + "s"
                + ", jvm=" + config.getPerformanceIntervalJvmSeconds() + "s"
                + ", gc=" + config.getPerformanceIntervalGcSeconds() + "s"
                + ", world=" + config.getPerformanceIntervalWorldSeconds() + "s"
                + ", chunk=" + config.getPerformanceIntervalChunkSeconds() + "s");
        sender.sendMessage("  Queue: pending=" + performance.queued()
                + ", sent=" + performance.sent() + ", dropped=" + performance.dropped());
        // No API key, player identity or IP is ever printed here.
    }

    private void dump(CommandSender sender) {
        if (!sender.hasPermission(USE) && !sender.hasPermission(ADMIN)) {
            sender.sendMessage("You need the " + USE + " permission to dump telemetry.");
            return;
        }
        if (ingestSender == null && performance == null) {
            sender.sendMessage("Telemetry is not available yet.");
            return;
        }
        int events = EventQueue.instance().size();
        int heartbeats = HeartbeatQueue.instance().size();
        int perf = performance == null ? 0 : performance.queued();
        sender.sendMessage("Redstat dump started: " + events + " event(s), "
                + heartbeats + " heartbeat(s), " + perf + " performance sample(s) queued.");
        Runnable task = () -> {
            try {
                if (ingestSender != null) {
                    ingestSender.flushAll();
                }
            } catch (RuntimeException e) {
                sender.sendMessage("Redstat dump: event/heartbeat flush failed ("
                        + e.getClass().getSimpleName() + ").");
            }
            try {
                if (performance != null) {
                    performance.dumpNow();
                }
            } catch (RuntimeException e) {
                sender.sendMessage("Redstat dump: performance dump failed ("
                        + e.getClass().getSimpleName() + ").");
            }
        };
        // Disk/HTTP work must never run on a Folia region tick thread.
        if (scheduler.isFolia()) {
            CompletableFuture.runAsync(task);
        } else {
            scheduler.runAsync(task);
        }
    }

    private void update(CommandSender sender) {
        if (!sender.hasPermission(UPDATE) && !sender.hasPermission(ADMIN)) {
            sender.sendMessage("You need the " + UPDATE + " permission to update the plugin.");
            return;
        }
        if (updateService == null) {
            sender.sendMessage("Redstat update is not available on this server.");
            return;
        }

        // GitHub and the jar download are network I/O: never run them on the
        // main/region tick thread. Progress messages are sent as they happen.
        Runnable task = () -> {
            UpdateResult result = updateService.update(
                    message -> sender.sendMessage("Redstat update: " + message));
            sender.sendMessage("Redstat update: " + result.message());
        };
        if (scheduler.isFolia()) {
            CompletableFuture.runAsync(task);
        } else {
            scheduler.runAsync(task);
        }
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage("You need the " + ADMIN + " permission to reload configuration.");
            return;
        }
        plugin.reloadConfig();
        config.load();
        sender.sendMessage("Configuration reloaded.");
    }

    private static void usage(CommandSender sender) {
        sender.sendMessage("Redstat commands:");
        sender.sendMessage("  /redstat setkey <key>   - set the API key (" + ADMIN + ")");
        sender.sendMessage("  /redstat status          - show status (" + USE + ")");
        sender.sendMessage("  /redstat performance     - show performance telemetry status (" + USE + ")");
        sender.sendMessage("  /redstat dump            - collect and send all telemetry now (" + USE + ")");
        sender.sendMessage("  /redstat update          - check for and install the latest release ("
                + UPDATE + "; restart required)");
        sender.sendMessage("  /redstat reload          - reload config (" + ADMIN + ")");
        sender.sendMessage("  /redstat help            - show this help");
    }
}
