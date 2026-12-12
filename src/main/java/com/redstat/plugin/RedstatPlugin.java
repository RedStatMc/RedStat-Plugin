package com.redstat.plugin;

import com.redstat.plugin.capture.HandshakeCaptureListener;
import com.redstat.plugin.capture.PlayerCaptureListener;
import com.redstat.plugin.commands.RedstatCommand;
import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.ingest.DiskBuffer;
import com.redstat.plugin.ingest.IngestClient;
import com.redstat.plugin.ingest.IngestSender;
import com.redstat.plugin.ingest.JdkHttpTransport;
import com.redstat.plugin.ingest.RetryPolicy;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.performance.PerformanceScheduler;
import com.redstat.plugin.queue.EventQueue;
import com.redstat.plugin.scheduler.Scheduler;
import com.redstat.plugin.scheduler.SchedulerFactory;
import com.redstat.plugin.tasks.HeartbeatTask;
import com.redstat.plugin.update.FilePluginInstaller;
import com.redstat.plugin.update.GitHubReleaseClient;
import com.redstat.plugin.update.JdkReleaseDownloader;
import com.redstat.plugin.update.PluginJarValidator;
import com.redstat.plugin.update.UpdateService;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;

/**
 * Plugin entry point. Owns shared services and the enable/disable lifecycle.
 *
 * <p>The ingest contract is defined by {@code web/docs/openapi.yaml}: events go
 * to {@code POST /v1/ingest/events} with the {@code X-API-Key} header. The key
 * is never logged.
 */
public final class RedstatPlugin extends JavaPlugin {

    private ConfigManager config;
    private WarningLogger warnings;
    private Scheduler scheduler;
    private IngestClient ingestClient;
    private DiskBuffer diskBuffer;
    private IngestSender ingestSender;
    private PerformanceScheduler performanceScheduler;
    private UpdateService updateService;

    @Override
    public void onEnable() {
        // Configuration first: the warning logger and later agents depend on it.
        config = new ConfigManager(this);
        config.load();

        // One-time server detection. Folia is driven reflectively; never via Bukkit.
        scheduler = SchedulerFactory.detect(this);

        // Rate-limited warnings keyed by reason; the API key is never a reason.
        warnings = new WarningLogger(this.getLogger(), config.getWarningRateLimitSeconds());

        // Keep the startup line concise and key-free.
        getLogger().info("Redstat " + getPluginMeta().getVersion()
                + " enabled (scheduler=" + (scheduler.isFolia() ? "Folia" : "Bukkit") + ").");

        // AGENT A: register listeners (PlayerJoin/PlayerQuit, handshake domain, server lifecycle)
        // here using config(), warnings(), scheduler() and capture queue APIs.
        getServer().getPluginManager().registerEvents(
                new PlayerCaptureListener(EventQueue.instance(), warnings(), config), this);
        HandshakeCaptureListener.register(this);
        // AGENT B: create the ingest client/batcher and register its timer via
        // scheduler().runTimerAsync(...) here.
        RetryPolicy retry = new RetryPolicy(config.getMaxAttempts(), config.getBaseDelayMs());
        ingestClient = new IngestClient(config.getApiKey(), new JdkHttpTransport(), retry, warnings);
        diskBuffer = new DiskBuffer(config.getMaxSizeMb(), warnings);
        ingestSender = new IngestSender(ingestClient, config, warnings, diskBuffer);
        diskBuffer.reload();
        long ticks = Math.max(1L, config.getFlushIntervalSeconds() * 20L);
        scheduler.runTimerAsync(ingestSender, ticks, ticks);
        scheduler.runAsync(() -> {
            try {
                IngestClient.ValidationResult result = ingestClient.validateKey();
                if (!result.success() && !"network".equals(result.reason())
                        && !"http_429".equals(result.reason())) {
                    warnings.warn("ingest.validation", "API key validation failed ("
                            + result.reason() + "); telemetry will be buffered locally");
                }
            } catch (Exception ignored) {
                // Telemetry must never break the server.
            }
        });
        // PERFORMANCE: additive telemetry subsystem; its own timers and bounded
        // queue are independent of join/quit capture and the heartbeat timer.
        performanceScheduler = new PerformanceScheduler(config, scheduler, warnings, ingestClient);
        performanceScheduler.start();
        // AGENT C: register /redstat commands, permissions and the heartbeat timer here.
        updateService = createUpdateService();
        getCommand("redstat").setExecutor(new RedstatCommand(
                config, scheduler, this, performanceScheduler, ingestSender, updateService));
        // 20 server ticks per second; clamp to >= 1 so the timer period stays valid.
        long heartbeatTicks = Math.max(1L, config.getHeartbeatIntervalSeconds() * 20L);
        scheduler.runTimerAsync(new HeartbeatTask(warnings), heartbeatTicks, heartbeatTicks);
        // AGENT D: install compatibility hooks/tests here.
    }

    private UpdateService createUpdateService() {
        String version = getPluginMeta().getVersion();
        String userAgent = "Redstat-Plugin/" + version
                + " (+https://github.com/" + GitHubReleaseClient.REPOSITORY + ")";
        Path dataFolder = getDataFolder().toPath();
        Path pluginJar = getFile() == null ? null : getFile().toPath();
        return new UpdateService(
                version,
                pluginJar,
                dataFolder.resolve("update"),
                dataFolder.resolve("backups"),
                new GitHubReleaseClient(new JdkHttpTransport(), userAgent),
                new JdkReleaseDownloader(userAgent),
                PluginJarValidator.redstat(),
                new FilePluginInstaller());
    }

    @Override
    public void onDisable() {
        // Clean shutdown hook. Telemetry must never block or crash the server.
        // AGENT B: flush the last batch / close the HTTP client here (best effort).
        if (ingestSender != null) {
            ingestSender.drainToDiskBuffer();
        }
        if (performanceScheduler != null) {
            performanceScheduler.stop();
        }
        // AGENT C: the Scheduler abstraction intentionally exposes no task handle.
        // The heartbeat is a repeating global-region/Bukkit timer owned by the
        // scheduler, which stops with the plugin/server; there is nothing to cancel.
    }

    /** Shared, already-loaded configuration. Never log {@link ConfigManager#getApiKey()}. */
    public ConfigManager config() {
        return config;
    }

    /** Shared rate-limited warning logger. */
    public WarningLogger warnings() {
        return warnings;
    }

    /** Detected scheduler abstraction (never the Bukkit scheduler on Folia). */
    public Scheduler scheduler() {
        return scheduler;
    }

    /** Shared ingest client; {@link IngestClient#lastResult()} is safe for status output. */
    public IngestClient ingestClient() {
        return ingestClient;
    }

    /** Durable fallback buffer and its counters, for {@code /redstat status}. */
    public DiskBuffer diskBuffer() {
        return diskBuffer;
    }

    /** Scheduled sender (also usable for a best-effort manual flush). */
    public IngestSender ingestSender() {
        return ingestSender;
    }

    /** Performance telemetry scheduler (may be absent during early startup). */
    public PerformanceScheduler performanceScheduler() {
        return performanceScheduler;
    }

    /** GitHub Releases updater used by {@code /redstat update}. */
    public UpdateService updateService() {
        return updateService;
    }
}
