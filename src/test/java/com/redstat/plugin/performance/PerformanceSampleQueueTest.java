package com.redstat.plugin.performance;

import com.redstat.plugin.model.PerformanceSample;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceSampleQueueTest {

    @Test
    void boundedQueueEvictsOldestAndCountsTheDrop() {
        PerformanceSampleQueue queue = new PerformanceSampleQueue(2);
        assertTrue(queue.offer(sample("a")));
        assertTrue(queue.offer(sample("b")));
        assertTrue(queue.offer(sample("c")));

        assertEquals(2, queue.size());
        assertEquals(1, queue.droppedCount());
        assertEquals(List.of("b", "c"), queue.peek(10).stream()
                .map(PerformanceSample::eventId).toList());
    }

    @Test
    void acknowledgingSentSamplesDoesNotRemoveANewerOneAfterEviction() {
        PerformanceSampleQueue queue = new PerformanceSampleQueue(2);
        queue.offer(sample("a"));
        queue.offer(sample("b"));
        List<PerformanceSample> inFlight = queue.peek(2);

        // The HTTP attempt is still running when the bounded queue evicts the
        // oldest sample and accepts a newer one. Positional removal would now
        // drop "c", which was never sent.
        queue.offer(sample("c"));
        queue.removeSent(inFlight);

        assertEquals(1, queue.size());
        assertEquals("c", queue.peek(1).get(0).eventId());
    }

    private static PerformanceSample sample(String id) {
        return new PerformanceSample(id, "2026-01-01T00:00:00Z", null,
                null, null, null, null, null, null, null, null);
    }
}
