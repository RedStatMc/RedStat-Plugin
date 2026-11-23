package com.redstat.plugin.queue;

import com.redstat.plugin.model.HeartbeatSample;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Thread-safe hand-off queue for periodic heartbeat samples. */
public final class HeartbeatQueue {
    private static final HeartbeatQueue INSTANCE = new HeartbeatQueue(128);

    private final Queue<HeartbeatSample> queue = new ConcurrentLinkedQueue<>();
    private final int capacity;

    public HeartbeatQueue(int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    public static HeartbeatQueue instance() {
        return INSTANCE;
    }

    public boolean offer(HeartbeatSample sample) {
        if (sample == null || size() >= capacity) {
            return false;
        }
        return queue.offer(sample);
    }

    public List<HeartbeatSample> drain(int max) {
        List<HeartbeatSample> batch = new ArrayList<>(Math.max(0, Math.min(max, 1000)));
        HeartbeatSample sample;
        while (batch.size() < max && (sample = queue.poll()) != null) {
            batch.add(sample);
        }
        return batch;
    }

    public int size() {
        return queue.size();
    }

    public void clear() {
        queue.clear();
    }
}
