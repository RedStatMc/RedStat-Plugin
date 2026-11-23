package com.redstat.plugin;

import com.redstat.plugin.capture.HandshakeCaptureListener;
import com.redstat.plugin.capture.PlayerCaptureListener;
import com.redstat.plugin.config.ConfigManager;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.queue.EventQueue;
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
                new PlayerCaptureListener(EventQueue.instance(), warnings()), this);
        HandshakeCaptureListener.register(this);
        // AGENT B: create the ingest client/batcher and register its timer via
        // scheduler().runTimerAsync(...) here.
        // AGENT C: register /redstat commands, permissions and the heartbeat timer here.
        // AGENT D: install compatibility hooks/tests here.
    }

    @Override
    public void onDisable() {
        // Clean shutdown hook. Telemetry must never block or crash the server.
        // AGENT B: flush the last batch / close the HTTP client here (best effort).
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
}
