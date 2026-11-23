package com.redstat.plugin.capture;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionRegistryTest {

    @Test
    void startAndFinishRoundTrip() {
        SessionRegistry registry = new SessionRegistry();
        UUID player = UUID.randomUUID();

        String sessionId = registry.start(player);
        assertNotNull(sessionId);
        assertNotNull(UUID.fromString(sessionId));
        assertEquals(1, registry.size());
        assertEquals(sessionId, registry.finish(player));
        assertEquals(0, registry.size());
    }

    @Test
    void unknownPlayerAndNullAreAbsent() {
        SessionRegistry registry = new SessionRegistry();
        assertNull(registry.finish(UUID.randomUUID()));
        assertNull(registry.finish(null));
        assertNull(registry.start(null));
        assertEquals(0, registry.size());
    }

    @Test
    void restartingReplacesTheSession() {
        SessionRegistry registry = new SessionRegistry();
        UUID player = UUID.randomUUID();
        String first = registry.start(player);
        String second = registry.start(player);
        assertNotEquals(first, second);
        assertEquals(second, registry.finish(player));
        assertNull(registry.finish(player));
    }

    @Test
    void concurrentStartAndFinish() throws Exception {
        SessionRegistry registry = new SessionRegistry();
        int count = 400;
        List<UUID> players = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            players.add(UUID.randomUUID());
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> starts = new ArrayList<>(count);
            for (UUID player : players) {
                starts.add(pool.submit(() -> registry.start(player)));
            }
            Set<String> ids = new HashSet<>();
            for (Future<String> future : starts) {
                String id = future.get(5, TimeUnit.SECONDS);
                assertNotNull(id);
                ids.add(id);
            }
            assertEquals(count, ids.size()); // every start got a unique id
            assertEquals(count, registry.size());

            List<Future<String>> finishes = new ArrayList<>(count);
            for (UUID player : players) {
                finishes.add(pool.submit(() -> registry.finish(player)));
            }
            Set<String> finished = new HashSet<>();
            for (Future<String> future : finishes) {
                finished.add(future.get(5, TimeUnit.SECONDS));
            }
            assertEquals(ids, finished);
            assertEquals(0, registry.size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentStartsForSamePlayerNeverThrow() throws Exception {
        SessionRegistry registry = new SessionRegistry();
        UUID player = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                futures.add(pool.submit(() -> registry.start(player)));
            }
            for (Future<String> future : futures) {
                assertNotNull(future.get(5, TimeUnit.SECONDS));
            }
            assertTrue(assertDoesNotThrow(() -> registry.finish(player)) != null);
        } finally {
            pool.shutdownNow();
        }
    }
}
