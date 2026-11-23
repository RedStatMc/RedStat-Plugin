package com.redstat.plugin.queue;

import com.redstat.plugin.model.RedstatEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/** Thread-safe, bounded hand-off queue between event capture and the HTTP sender. */
public final class EventQueue {
    private static final EventQueue INSTANCE = new EventQueue(10_000);

    private final Queue<RedstatEvent> queue = new ConcurrentLinkedQueue<>();
    private final int capacity;
    private final AtomicLong dropped = new AtomicLong();

    public EventQueue(int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    public static EventQueue instance() {
        return INSTANCE;
    }

    /** Enqueue one event. Returns false (and counts a drop) when full. */
    public boolean offer(RedstatEvent event) {
        if (event == null) {
            return false;
        }
        if (size() >= capacity) {
            dropped.incrementAndGet();
            return false;
        }
        return queue.offer(event);
    }

    /** Remove and return up to {@code max} events in FIFO order. */
    public List<RedstatEvent> drain(int max) {
        List<RedstatEvent> batch = new ArrayList<>(Math.max(0, Math.min(max, 1000)));
        RedstatEvent event;
        while (batch.size() < max && (event = queue.poll()) != null) {
            batch.add(event);
        }
        return batch;
    }

    public int size() {
        return queue.size();
    }

    public long droppedCount() {
        return dropped.get();
    }

    public void clear() {
        queue.clear();
    }
}
