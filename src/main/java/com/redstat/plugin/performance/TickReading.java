package com.redstat.plugin.performance;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One defensive tick reading from a platform provider.
 *
 * <p>{@code tps} is Paper's 1/5/15 minute array when the platform exposes it,
 * {@code tickTimesMs} is already converted from nanoseconds, and
 * {@code regionTps} holds Folia region values only. A Folia provider always
 * leaves the global fields empty: region TPS is never averaged into a fake
 * global TPS or MSPT.
 */
public record TickReading(
        double[] tps,
        double[] tickTimesMs,
        Double averageTickTimeMs,
        Map<String, Double> regionTps,
        String unavailableReason
) {

    public static final int TPS_WINDOW_COUNT = 3;

    public TickReading {
        tps = finiteNonNegative(tps);
        tickTimesMs = finiteNonNegative(tickTimesMs);
        if (averageTickTimeMs != null
                && (!Double.isFinite(averageTickTimeMs) || averageTickTimeMs < 0d)) {
            averageTickTimeMs = null;
        }
        Map<String, Double> regions = new LinkedHashMap<>();
        if (regionTps != null) {
            for (Map.Entry<String, Double> entry : regionTps.entrySet()) {
                Double value = entry.getValue();
                if (entry.getKey() == null || value == null
                        || !Double.isFinite(value) || value < 0d) {
                    continue;
                }
                regions.put(entry.getKey(), value);
            }
        }
        regionTps = Map.copyOf(regions);
        if (unavailableReason != null && unavailableReason.isBlank()) {
            unavailableReason = null;
        }
    }

    /** Reading with no values and a stable reason token. */
    public static TickReading unavailable(String reason) {
        return new TickReading(new double[0], new double[0], null, Map.of(),
                reason == null || reason.isBlank() ? "unavailable" : reason);
    }

    /** True when at least one real value was read. */
    public boolean available() {
        return unavailableReason == null && (tps.length > 0 || tickTimesMs.length > 0
                || averageTickTimeMs != null || !regionTps.isEmpty());
    }

    /** True when Paper-style global tick values are present. */
    public boolean hasGlobal() {
        return tps.length > 0 || averageTickTimeMs != null;
    }

    /** Thin wrapper around the payload builder's explicit window getters. */
    public Double tpsAt(int windowIndex) {
        return windowIndex >= 0 && windowIndex < tps.length ? tps[windowIndex] : null;
    }

    /** Paper's one-minute TPS average, or null when unavailable. */
    public Double tpsOneMinute() {
        return tpsAt(0);
    }

    /** Paper's five-minute TPS average, or null when unavailable. */
    public Double tpsFiveMinutes() {
        return tpsAt(1);
    }

    /** Paper's fifteen-minute TPS average, or null when unavailable. */
    public Double tpsFifteenMinutes() {
        return tpsAt(2);
    }

    private static double[] finiteNonNegative(double[] values) {
        if (values == null || values.length == 0) {
            return new double[0];
        }
        double[] copy = new double[values.length];
        int kept = 0;
        for (double value : values) {
            if (Double.isFinite(value) && value >= 0d) {
                copy[kept++] = value;
            }
        }
        if (kept == values.length) {
            return copy;
        }
        double[] trimmed = new double[kept];
        System.arraycopy(copy, 0, trimmed, 0, kept);
        return trimmed;
    }
}
