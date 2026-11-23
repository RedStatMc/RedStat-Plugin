package com.redstat.plugin.queue;

import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.util.TimeUtil;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Behaviour of the shared heartbeat hand-off queue (master code). */
class HeartbeatQueueTest {

    private static HeartbeatSample sample(int count) {
        return new HeartbeatSample(count, TimeUtil.nowIso());
    }

    @Test
    void offerAndDrainAreFifo() {
        HeartbeatQueue queue = new HeartbeatQueue(4);
        assertTrue(queue.offer(sample(1)));
        assertTrue(queue.offer(sample(2)));
        assertTrue(queue.offer(sample(3)));

        List<Integer> counts = queue.drain(10).stream().map(HeartbeatSample::onlineCount).toList();

        assertEquals(List.of(1, 2, 3), counts);
        assertEquals(0, queue.size());
    }

    @Test
    void drainRespectsMax() {
        HeartbeatQueue queue = new HeartbeatQueue(4);
        queue.offer(sample(7));
        queue.offer(sample(8));

        assertEquals(1, queue.drain(1).size());
        assertEquals(1, queue.size());
        assertEquals(8, queue.drain(5).get(0).onlineCount());
        assertTrue(queue.drain(5).isEmpty());
        assertEquals(0, queue.size());
    }

    @Test
    void capacityRejectsFurtherSamples() {
        HeartbeatQueue queue = new HeartbeatQueue(2);
        assertTrue(queue.offer(sample(1)));
        assertTrue(queue.offer(sample(2)));
        assertFalse(queue.offer(sample(3)));
        assertEquals(2, queue.size());

        queue.clear();
        assertEquals(0, queue.size());
        assertTrue(queue.offer(sample(4)));
        assertEquals(4, queue.drain(1).get(0).onlineCount());
    }

    @Test
    void nullSamplesAreRejected() {
        HeartbeatQueue queue = new HeartbeatQueue(2);
        assertFalse(queue.offer(null));
        assertEquals(0, queue.size());
        assertTrue(queue.drain(2).isEmpty());
    }
}
