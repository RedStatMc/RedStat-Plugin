package com.redstat.plugin.performance;

import org.bukkit.Bukkit;

import java.util.Map;

/**
 * Paper tick provider backed by Bukkit's Paper API.
 *
 * <p>The raw values are {@code Bukkit.getTPS()} (1/5/15 minute averages),
 * {@code Bukkit.getTickTimes()} (nanoseconds per tick) and
 * {@code Bukkit.getAverageTickTime()} (already milliseconds). Tick times are
 * converted to milliseconds here; invalid/zero entries are discarded, never
 * replaced with a guess. A {@link TickSource} seam keeps the conversion testable
 * without a running server.
 */
public final class PaperPerformanceProvider implements PerformanceProvider {

    /** Raw platform values; tick times are still nanoseconds here. */
    public record RawTicks(double[] tps, long[] tickTimesNanos, Double averageTickTimeMs) {
    }

    /** Testable source of raw values. */
    @FunctionalInterface
    public interface TickSource {
        RawTicks read();
    }

    private final TickSource source;

    /** Production constructor: live Bukkit/Paper static accessors. */
    public PaperPerformanceProvider() {
        this(PaperPerformanceProvider::bukkit);
    }

    /** Testable constructor: no Bukkit calls are made when a source is supplied. */
    public PaperPerformanceProvider(TickSource source) {
        this.source = source == null ? PaperPerformanceProvider::bukkit : source;
    }

    @Override
    public String platform() {
        return "paper";
    }

    @Override
    public TickReading read() {
        RawTicks raw;
        try {
            raw = source.read();
        } catch (RuntimeException | LinkageError e) {
            return TickReading.unavailable("bukkit_tick_api_unavailable");
        }
        return fromRaw(raw);
    }

    /** Converts a raw reading into a validated {@link TickReading}. */
    public static TickReading fromRaw(RawTicks raw) {
        if (raw == null) {
            return TickReading.unavailable("bukkit_tick_api_unavailable");
        }
        double[] tps = raw.tps() == null ? new double[0] : raw.tps();
        double[] millis = nanosToMillis(raw.tickTimesNanos());
        Double average = raw.averageTickTimeMs();
        if (average != null && (!Double.isFinite(average) || average < 0d)) {
            average = null;
        }
        if (tps.length == 0 && millis.length == 0 && average == null) {
            return TickReading.unavailable("bukkit_tick_api_unavailable");
        }
        return new TickReading(tps, millis, average, Map.of(), null);
    }

    /** Nanoseconds → milliseconds; non-positive and absurd values are dropped. */
    public static double[] nanosToMillis(long[] tickTimesNanos) {
        if (tickTimesNanos == null || tickTimesNanos.length == 0) {
            return new double[0];
        }
        double[] result = new double[tickTimesNanos.length];
        int kept = 0;
        for (long nanos : tickTimesNanos) {
            if (nanos <= 0L) {
                continue;
            }
            double ms = nanos / 1_000_000.0d;
            // A tick over a minute is never a real tick time; drop bad samples.
            if (Double.isFinite(ms) && ms < 60_000.0d) {
                result[kept++] = ms;
            }
        }
        if (kept == result.length) {
            return result;
        }
        double[] trimmed = new double[kept];
        System.arraycopy(result, 0, trimmed, 0, kept);
        return trimmed;
    }

    private static RawTicks bukkit() {
        return new RawTicks(Bukkit.getTPS(), Bukkit.getTickTimes(), Bukkit.getAverageTickTime());
    }
}
