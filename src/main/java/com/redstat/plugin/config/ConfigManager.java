package com.redstat.plugin.config;

import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loads and saves {@code config.yml} with phase-1 defaults, and exposes typed
 * getters. The API key is stored here but is never logged by this class.
 *
 * <p>The API endpoint itself is fixed in {@link ApiEndpoint}; there is no
 * {@code api.base-url} setting anymore. Older config files that still contain
 * one are migrated by removing the obsolete key on load.
 */
public final class ConfigManager {

    /** Keys from older releases that are no longer valid configuration. */
    private static final String[] OBSOLETE_KEYS = {"api.base-url", "api.url"};

    /** Canonical defaults, in the order they should be written to config.yml. */
    private static final Map<String, Object> DEFAULTS = new LinkedHashMap<>();

    static {
        DEFAULTS.put("api.key", "");
        DEFAULTS.put("capture.ip", true);
        DEFAULTS.put("ingest.batch-size", 100);
        DEFAULTS.put("ingest.flush-interval-seconds", 5);
        DEFAULTS.put("retry.max-attempts", 5);
        DEFAULTS.put("retry.base-delay-ms", 500);
        DEFAULTS.put("buffer.max-size-mb", 8);
        DEFAULTS.put("warnings.rate-limit-seconds", 60);
        DEFAULTS.put("heartbeat.interval-seconds", 30);
        DEFAULTS.put("performance.enabled", true);
        DEFAULTS.put("performance.interval-summary-seconds", 15);
        DEFAULTS.put("performance.interval-jvm-seconds", 15);
        DEFAULTS.put("performance.interval-gc-seconds", 30);
        DEFAULTS.put("performance.interval-world-seconds", 60);
        DEFAULTS.put("performance.interval-chunk-seconds", 60);
        DEFAULTS.put("performance.advanced.enabled", false);
        DEFAULTS.put("performance.entities.enabled", true);
        DEFAULTS.put("performance.chunks.enabled", true);
        DEFAULTS.put("debug", false);
    }

    private final Plugin plugin;

    public ConfigManager(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Fills in any missing defaults, removes obsolete keys from older releases
     * and persists the file, then tightens its permissions. Removing a stale
     * {@code api.base-url} is intentionally best-effort and never prevents the
     * plugin from enabling.
     */
    public void load() {
        boolean removedObsolete = false;
        for (String key : OBSOLETE_KEYS) {
            if (plugin.getConfig().isSet(key)) {
                plugin.getConfig().set(key, null);
                removedObsolete = true;
            }
        }
        for (Map.Entry<String, Object> entry : DEFAULTS.entrySet()) {
            if (!plugin.getConfig().isSet(entry.getKey())) {
                plugin.getConfig().set(entry.getKey(), entry.getValue());
            }
        }
        if (removedObsolete && plugin.getLogger() != null) {
            plugin.getLogger().info("Removed obsolete API URL configuration; the RedStat endpoint is fixed at "
                    + ApiEndpoint.BASE_URL + ".");
        }
        save();
    }

    /** Persists the current config and attempts to make it owner-only. */
    public void save() {
        plugin.saveConfig();
        tightenPermissions(configFile());
    }

    /** Absolute path of the plugin's config.yml (best effort; data folder may be null in tests). */
    public Path configFile() {
        return plugin.getDataFolder().toPath().resolve("config.yml");
    }

    /**
     * Best-effort POSIX {@code rw-------} permissions. Never throws: Windows and
     * non-POSIX filesystems simply return {@code false} and enable continues.
     *
     * @return true if the permissions were applied
     */
    public static boolean tightenPermissions(Path path) {
        if (path == null) {
            return false;
        }
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
            return true;
        } catch (UnsupportedOperationException | IOException | SecurityException ignored) {
            // Windows / non-POSIX FS / missing file: never fail plugin enable.
            return false;
        }
    }

    public String getString(String path) {
        return plugin.getConfig().getString(path);
    }

    public int getInt(String path) {
        return plugin.getConfig().getInt(path);
    }

    public long getLong(String path) {
        return plugin.getConfig().getLong(path);
    }

    public boolean getBoolean(String path) {
        return plugin.getConfig().getBoolean(path);
    }

    /** Set an arbitrary path (used by {@code /redstat setkey}). Call {@link #save()} after. */
    public void set(String path, Object value) {
        plugin.getConfig().set(path, value);
    }

    // ---- Named convenience getters for the other plugin agents -----------------

    /** The raw API key. NEVER include this in a log message or command response. */
    public String getApiKey() {
        return getString("api.key");
    }

    /** Whether the join listener may read the player's IP for country attribution. */
    public boolean isCaptureIp() {
        return getBoolean("capture.ip");
    }

    /** A short masked prefix suitable for {@code /redstat status}. */
    public String getMaskedApiKey() {
        String key = getApiKey();
        if (key == null || key.isEmpty()) {
            return "<unset>";
        }
        // A short key has no safe prefix: even four characters would reveal it.
        if (key.length() <= 4) {
            return "********";
        }
        return key.substring(0, 4) + "********";
    }

    public int getBatchSize() {
        return getInt("ingest.batch-size");
    }

    public int getFlushIntervalSeconds() {
        return getInt("ingest.flush-interval-seconds");
    }

    public int getMaxAttempts() {
        return getInt("retry.max-attempts");
    }

    public long getBaseDelayMs() {
        return getLong("retry.base-delay-ms");
    }

    public int getMaxSizeMb() {
        return getInt("buffer.max-size-mb");
    }

    public long getWarningRateLimitSeconds() {
        return getLong("warnings.rate-limit-seconds");
    }

    public long getHeartbeatIntervalSeconds() {
        return getLong("heartbeat.interval-seconds");
    }

    // ---- Performance telemetry --------------------------------------------

    public boolean isPerformanceEnabled() {
        return getBoolean("performance.enabled");
    }

    public long getPerformanceIntervalSummarySeconds() {
        return getLong("performance.interval-summary-seconds");
    }

    public long getPerformanceIntervalJvmSeconds() {
        return getLong("performance.interval-jvm-seconds");
    }

    public long getPerformanceIntervalGcSeconds() {
        return getLong("performance.interval-gc-seconds");
    }

    public long getPerformanceIntervalWorldSeconds() {
        return getLong("performance.interval-world-seconds");
    }

    public long getPerformanceIntervalChunkSeconds() {
        return getLong("performance.interval-chunk-seconds");
    }

    /** Master gate for per-world, per-entity and per-chunk collection. */
    public boolean isPerformanceAdvancedEnabled() {
        return getBoolean("performance.advanced.enabled");
    }

    public boolean isPerformanceEntitiesEnabled() {
        return getBoolean("performance.entities.enabled");
    }

    public boolean isPerformanceChunksEnabled() {
        return getBoolean("performance.chunks.enabled");
    }

    public boolean isDebug() {
        return getBoolean("debug");
    }
}
