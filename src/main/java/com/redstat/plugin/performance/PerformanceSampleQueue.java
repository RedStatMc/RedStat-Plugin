package com.redstat.plugin.performance;

import com.redstat.plugin.model.PerformanceSample;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Small bounded queue of unsent samples. When full the oldest sample is
 * dropped (and counted) so telemetry can never grow without limit. Failed
 * sends remain at the head of the queue for the next attempt.
 */
public final class PerformanceSampleQueue {

    private final int capacity;
    private final Deque<PerformanceSample> samples = new ArrayDeque<>();
    private long dropped;

    public PerformanceSampleQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be > 0");
        }
        this.capacity = capacity;
    }

    /** Adds a sample, evicting the oldest entry when the queue is full. */
    public synchronized boolean offer(PerformanceSample sample) {
        if (sample == null) {
            return false;
        }
        if (samples.size() >= capacity) {
            samples.pollFirst();
            dropped++;
        }
        samples.addLast(sample);
        return true;
    }

    /** Copies up to {@code max} head samples without removing them. */
    public synchronized List<PerformanceSample> peek(int max) {
        if (max <= 0 || samples.isEmpty()) {
            return List.of();
        }
        List<PerformanceSample> result = new ArrayList<>(Math.min(max, samples.size()));
        for (PerformanceSample sample : samples) {
            if (result.size() >= max) {
                break;
            }
            result.add(sample);
        }
        return result;
    }

    /** Removes the first {@code count} samples after a successful send. */
    public synchronized void remove(int count) {
        for (int i = 0; i < count && !samples.isEmpty(); i++) {
            samples.pollFirst();
        }
    }

    /**
     * Removes exactly the samples that were sent, identified by event id.
     *
     * <p>While an HTTP attempt is in flight the bounded queue may evict the
     * oldest sample and accept a newer one. Removing by position would then
     * acknowledge a sample that was never sent; matching by id keeps the newer
     * sample queued.
     */
    public synchronized void removeSent(List<PerformanceSample> sent) {
        if (sent == null || sent.isEmpty() || samples.isEmpty()) {
            return;
        }
        Set<String> ids = new HashSet<>();
        for (PerformanceSample sample : sent) {
            if (sample != null && sample.eventId() != null) {
                ids.add(sample.eventId());
            }
        }
        if (!ids.isEmpty()) {
            samples.removeIf(sample -> sample != null && ids.contains(sample.eventId()));
        }
    }

    public synchronized int size() {
        return samples.size();
    }

    public synchronized long droppedCount() {
        return dropped;
    }

    public synchronized void clear() {
        samples.clear();
    }
}
