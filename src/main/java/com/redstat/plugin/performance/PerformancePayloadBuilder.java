package com.redstat.plugin.performance;

import com.redstat.plugin.model.PerformanceSample;
import com.redstat.plugin.util.TimeUtil;
import org.bukkit.Bukkit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Builds the snake_case {@link PerformanceSample} model. All identifiers and
 * server metadata come from injectable suppliers, so tests can run without a
 * Bukkit server and no API key or player IP can enter a sample.
 */
public final class PerformancePayloadBuilder {

    /** Already-assembled sections; null sections are omitted from the JSON. */
    public record SampleParts(
            String eventId,
            String timestamp,
            Map<String, Object> server,
            Map<String, Object> tick,
            Map<String, Object> jvm,
            Map<String, Object> gc,
            Map<String, Object> world,
            Map<String, Object> entities,
            Map<String, Object> chunks,
            Map<String, Object> player,
            Map<String, Object> availability
    ) {
    }

    private final Supplier<Map<String, Object>> serverSupplier;
    private final Supplier<String> idSupplier;
    private final Supplier<String> timestampSupplier;

    public PerformancePayloadBuilder() {
        this(PerformancePayloadBuilder::bukkitServer, TimeUtil::newId, TimeUtil::nowIso);
    }

    public PerformancePayloadBuilder(Supplier<Map<String, Object>> serverSupplier,
                                     Supplier<String> idSupplier,
                                     Supplier<String> timestampSupplier) {
        this.serverSupplier = serverSupplier == null ? LinkedHashMap::new : serverSupplier;
        this.idSupplier = idSupplier == null ? TimeUtil::newId : idSupplier;
        this.timestampSupplier = timestampSupplier == null ? TimeUtil::nowIso : timestampSupplier;
    }

    /** Fresh server metadata snapshot (no key, IP, player identity or chat data). */
    public Map<String, Object> serverSnapshot() {
        try {
            return new LinkedHashMap<>(serverSupplier.get());
        } catch (RuntimeException | LinkageError e) {
            Map<String, Object> unavailable = new LinkedHashMap<>();
            unavailable.put("available", false);
            return unavailable;
        }
    }

    /** Builds one sample, generating an id/timestamp only when not supplied. */
    public PerformanceSample build(SampleParts parts) {
        if (parts == null) {
            throw new IllegalArgumentException("parts must not be null");
        }
        String eventId = parts.eventId() == null ? idSupplier.get() : parts.eventId();
        String timestamp = parts.timestamp() == null ? timestampSupplier.get() : parts.timestamp();
        Map<String, Object> server = parts.server() == null ? serverSnapshot() : parts.server();
        return new PerformanceSample(eventId, timestamp, server, parts.tick(), parts.jvm(),
                parts.gc(), parts.world(), parts.entities(), parts.chunks(), parts.player(),
                parts.availability());
    }

    /** Default metadata source; each read is independently defensive. */
    public static Map<String, Object> bukkitServer() {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            put(out, "version", Bukkit.getVersion());
            put(out, "minecraft_version", Bukkit.getMinecraftVersion());
            put(out, "bukkit_version", Bukkit.getBukkitVersion());
        } catch (RuntimeException | LinkageError ignored) {
            // Server not running (unit tests): omit the fields.
        }
        try {
            // Online/max are global player counters and safe to read off the
            // tick thread. World state is deliberately not read here: world
            // counts belong to the opt-in advanced collectors, which run only
            // on the region-safe path.
            out.put("online_players", Bukkit.getOnlinePlayers().size());
            out.put("max_players", Bukkit.getMaxPlayers());
        } catch (RuntimeException | LinkageError ignored) {
            // Omit rather than guess.
        }
        out.put("available", !out.isEmpty());
        return Collections.unmodifiableMap(out);
    }

    private static void put(Map<String, Object> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value);
        }
    }
}
