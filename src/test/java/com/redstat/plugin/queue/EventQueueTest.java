package com.redstat.plugin.queue;

import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.util.TimeUtil;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Behaviour of the shared capture -> ingest hand-off queue (master code). */
class EventQueueTest {

    private static RedstatEvent event(String id) {
        return new RedstatEvent("join", id, UUID.randomUUID().toString(),
                "session-" + id, TimeUtil.nowIso(), "play.example.com");
    }

    @Test
    void drainIsFifo() {
        EventQueue queue = new EventQueue(8);
        assertTrue(queue.offer(event("a")));
        assertTrue(queue.offer(event("b")));
        assertTrue(queue.offer(event("c")));

        List<String> ids = queue.drain(8).stream().map(RedstatEvent::eventId).toList();

        assertEquals(List.of("a", "b", "c"), ids);
        assertEquals(0, queue.size());
    }

    @Test
    void drainHonoursMaxAndLeavesRemainder() {
        EventQueue queue = new EventQueue(8);
        for (int i = 0; i < 5; i++) {
            assertTrue(queue.offer(event("e" + i)));
        }

        assertEquals(List.of("e0", "e1"),
                queue.drain(2).stream().map(RedstatEvent::eventId).toList());
        assertEquals(3, queue.size());
        assertEquals(List.of("e2", "e3", "e4"),
                queue.drain(99).stream().map(RedstatEvent::eventId).toList());
        assertTrue(queue.drain(5).isEmpty());
        assertTrue(queue.drain(0).isEmpty());
        assertEquals(0, queue.droppedCount());
    }

    @Test
    void fullQueueRejectsOffersAndCountsDrops() {
        EventQueue queue = new EventQueue(2);
        assertTrue(queue.offer(event("one")));
        assertTrue(queue.offer(event("two")));
        assertEquals(0, queue.droppedCount());

        assertFalse(queue.offer(event("three")));
        assertFalse(queue.offer(event("four")));
        assertEquals(2, queue.droppedCount());
        assertEquals(2, queue.size());
        assertEquals(List.of("one", "two"),
                queue.drain(10).stream().map(RedstatEvent::eventId).toList());
    }

    @Test
    void nullOffersAreRejectedAndDoNotCountAsDrops() {
        EventQueue queue = new EventQueue(2);
        assertFalse(queue.offer(null));
        assertEquals(0, queue.droppedCount());
        assertEquals(0, queue.size());
    }

    @Test
    void concurrentProducersLoseNoEvents() throws Exception {
        final int producers = 6;
        final int perProducer = 300;
        final int total = producers * perProducer;
        EventQueue queue = new EventQueue(total * 2); // no capacity pressure in this test

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(producers);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < producers; t++) {
                final int producer = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < perProducer; i++) {
                        queue.offer(event("t" + producer + "-" + i));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(total, queue.size());
        assertEquals(0, queue.droppedCount());

        List<RedstatEvent> drained = queue.drain(total + 10);
        Set<String> ids = new HashSet<>();
        for (RedstatEvent event : drained) {
            assertTrue(ids.add(event.eventId()), "duplicate event id: " + event.eventId());
        }
        assertEquals(total, ids.size(), "events were lost under concurrent offers");
        assertEquals(0, queue.size());
    }

    @Test
    void clearRemovesEverythingWithoutCountingDrops() {
        EventQueue queue = new EventQueue(4);
        queue.offer(event("a"));
        queue.offer(event("b"));

        queue.clear();

        assertEquals(0, queue.size());
        assertTrue(queue.drain(10).isEmpty());
        assertEquals(0, queue.droppedCount());
    }
}
