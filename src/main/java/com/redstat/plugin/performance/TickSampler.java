package com.redstat.plugin.performance;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * Bounded ring buffer of local tick times in milliseconds.
 *
 * <p>Sampling is continuous but entirely local: callers feed it from the
 * existing {@link com.redstat.plugin.scheduler.Scheduler} timer abstraction.
 * No network, disk or world access happens here. Percentiles are nearest-rank
 * snapshots; spike counters are cumulative since construction (or last clear).
 */
public final class TickSampler {

    public static final int DEFAULT_CAPACITY = 600;
    public static final double SPIKE_50_MS = 50.0d;
    public static final double SPIKE_100_MS = 100.0d;
    public static final double SPIKE_250_MS = 250.0d;

    private final int capacity;
    private final double[] samples;
    private final Object lock = new Object();
    private final LongAdder spike50 = new LongAdder();
    private final LongAdder spike100 = new LongAdder();
    private final LongAdder spike250 = new LongAdder();
    private int cursor;
    private int size;

    public TickSampler() {
        this(DEFAULT_CAPACITY);
    }

    /** @param capacity maximum retained samples; must be positive */
    public TickSampler(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be > 0");
        }
        this.capacity = capacity;
        this.samples = new double[capacity];
    }

    /** Converts and adds raw Paper tick times (nanoseconds); null/empty is a no-op. */
    public void addNanos(long[] tickTimesNanos) {
        addMillis(PaperPerformanceProvider.nanosToMillis(tickTimesNanos));
    }

    /** Adds every valid value, ignoring null arrays, NaN, infinities and non-positive times. */
    public void addMillis(double[] values) {
        if (values == null) {
            return;
        }
        for (double value : values) {
            addMillis(value);
        }
    }

    /** Adds one valid sample, overwriting the oldest entry when the buffer is full. */
    public void addMillis(double value) {
        if (!Double.isFinite(value) || value <= 0d || value >= 60_000.0d) {
            return;
        }
        synchronized (lock) {
            samples[cursor] = value;
            cursor = (cursor + 1) % capacity;
            if (size < capacity) {
                size++;
            }
        }
        if (value > SPIKE_50_MS) {
            spike50.increment();
        }
        if (value > SPIKE_100_MS) {
            spike100.increment();
        }
        if (value > SPIKE_250_MS) {
            spike250.increment();
        }
    }

    /** Number of currently retained samples (never above capacity). */
    public int size() {
        synchronized (lock) {
            return size;
        }
    }

    public int capacity() {
        return capacity;
    }

    /** Oldest-to-newest copy of the retained samples. */
    public double[] snapshot() {
        synchronized (lock) {
            double[] copy = new double[size];
            if (size == 0) {
                return copy;
            }
            int start = size < capacity ? 0 : cursor;
            for (int i = 0; i < size; i++) {
                copy[i] = samples[(start + i) % capacity];
            }
            return copy;
        }
    }

    /** Nearest-rank percentile in [0,1]; null for empty or invalid input. */
    public Double percentile(double percentile) {
        if (!Double.isFinite(percentile)) {
            return null;
        }
        double[] copy = snapshot();
        if (copy.length == 0) {
            return null;
        }
        double clamped = Math.max(0d, Math.min(1d, percentile));
        Arrays.sort(copy);
        int rank = (int) Math.ceil(clamped * copy.length) - 1;
        return copy[Math.max(0, Math.min(copy.length - 1, rank))];
    }

    public Double p50() {
        return percentile(0.50d);
    }

    public Double p95() {
        return percentile(0.95d);
    }

    public Double p99() {
        return percentile(0.99d);
    }

    /** Smallest retained value, or null when empty. */
    public Double min() {
        double[] copy = snapshot();
        if (copy.length == 0) {
            return null;
        }
        double result = Double.POSITIVE_INFINITY;
        for (double value : copy) {
            result = Math.min(result, value);
        }
        return result;
    }

    /** Largest retained value, or null when empty. */
    public Double max() {
        double[] copy = snapshot();
        if (copy.length == 0) {
            return null;
        }
        double result = Double.NEGATIVE_INFINITY;
        for (double value : copy) {
            result = Math.max(result, value);
        }
        return result;
    }

    /** Cumulative spike counters; the keys are the payload's snake_case names. */
    public Map<String, Long> spikes() {
        Map<String, Long> result = new LinkedHashMap<>();
        result.put("spike_50_ms", spike50.sum());
        result.put("spike_100_ms", spike100.sum());
        result.put("spike_250_ms", spike250.sum());
        return result;
    }

    /** Clears samples and counters. */
    public void clear() {
        synchronized (lock) {
            Arrays.fill(samples, 0d);
            cursor = 0;
            size = 0;
        }
        spike50.reset();
        spike100.reset();
        spike250.reset();
    }
}
