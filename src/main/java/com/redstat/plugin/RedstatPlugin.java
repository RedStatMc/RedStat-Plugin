package com.redstat.plugin;

import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.ingest.DiskBuffer;
import com.redstat.plugin.ingest.IngestClient;
import com.redstat.plugin.ingest.IngestSender;
import com.redstat.plugin.ingest.JdkHttpTransport;
import com.redstat.plugin.ingest.RetryPolicy;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.scheduler.Scheduler;
import com.redstat.plugin.scheduler.SchedulerFactory;
import org.bukkit.plugin.java.JavaPlugin;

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
        // AGENT B: create the ingest client/batcher and register its timer via
        // scheduler().runTimerAsync(...) here.
        RetryPolicy retry = new RetryPolicy(config.getMaxAttempts(), config.getBaseDelayMs());
        ingestClient = new IngestClient(config.getBaseUrl(), config.getApiKey(),
                new JdkHttpTransport(), retry, warnings);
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
        // AGENT C: register /redstat commands, permissions and the heartbeat timer here.
        // AGENT D: install compatibility hooks/tests here.
    }

    @Override
    public void onDisable() {
        // Clean shutdown hook. Telemetry must never block or crash the server.
        // AGENT B: flush the last batch / close the HTTP client here (best effort).
        if (ingestSender != null) {
            ingestSender.drainToDiskBuffer();
        }
        // AGENT C: cancel the heartbeat task here.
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
}
