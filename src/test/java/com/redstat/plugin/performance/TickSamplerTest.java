package com.redstat.plugin.performance;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TickSamplerTest {

    @Test
    void ringBufferIsBoundedAndKeepsNewestSamples() {
        TickSampler sampler = new TickSampler(3);
        for (double value : new double[]{10d, 20d, 30d, 40d, 50d}) {
            sampler.addMillis(value);
        }

        assertEquals(3, sampler.size());
        assertEquals(3, sampler.capacity());
        assertArrayEquals(new double[]{30d, 40d, 50d}, sampler.snapshot(), 1e-9);
    }

    @Test
    void percentilesUseNearestRankAndEmptyBuffersReturnNull() {
        TickSampler sampler = new TickSampler(10);
        for (double value : new double[]{5d, 10d, 15d, 20d, 100d}) {
            sampler.addMillis(value);
        }

        assertEquals(15d, sampler.p50(), 1e-9);
        assertEquals(100d, sampler.p95(), 1e-9);
        assertEquals(100d, sampler.p99(), 1e-9);
        assertEquals(100d, sampler.percentile(2d), 1e-9); // clamped to 1.0
        assertNull(sampler.percentile(Double.NaN));

        TickSampler empty = new TickSampler();
        assertNull(empty.p50());
        assertNull(empty.p95());
        assertNull(empty.p99());
        assertNull(empty.min());
        assertNull(empty.max());
    }

    @Test
    void minMaxAreComputedFromTheRetainedWindow() {
        TickSampler sampler = new TickSampler(2);
        sampler.addMillis(new double[]{7d, 42d, 9d});

        assertEquals(9d, sampler.min(), 1e-9);
        assertEquals(42d, sampler.max(), 1e-9);
    }

    @Test
    void spikeCountersAreCumulativeAndInvalidSamplesAreIgnored() {
        TickSampler sampler = new TickSampler(4);
        sampler.addMillis(new double[]{25d, 60d, 120d, 300d, -1d,
                Double.NaN, Double.POSITIVE_INFINITY});

        Map<String, Long> spikes = sampler.spikes();
        assertEquals(3L, spikes.get("spike_50_ms"));
        assertEquals(2L, spikes.get("spike_100_ms"));
        assertEquals(1L, spikes.get("spike_250_ms"));
        assertEquals(4, sampler.size());

        sampler.clear();
        assertEquals(0, sampler.size());
        assertTrue(sampler.spikes().values().stream().allMatch(value -> value == 0L));
    }

    @Test
    void nanosAreConvertedToMillisAndBadValuesDropped() {
        TickSampler sampler = new TickSampler(10);
        sampler.addNanos(new long[]{50_000_000L, 100_000_000L, 0L, -1L});

        assertArrayEquals(new double[]{50d, 100d}, sampler.snapshot(), 1e-9);
        assertDoesNotThrow(() -> sampler.addNanos(null));
        assertEquals(2, sampler.size());
    }
}
