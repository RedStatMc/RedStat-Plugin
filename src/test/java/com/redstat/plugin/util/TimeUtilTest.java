package com.redstat.plugin.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeUtilTest {

    @Test
    void nowIsoIsUtcAndRoundTrips() {
        String now = TimeUtil.nowIso();
        assertTrue(now.endsWith("Z"), "timestamp must be UTC: " + now);

        Instant parsed = Instant.parse(now);
        assertEquals(now, TimeUtil.toIso(parsed));
        assertEquals("2026-11-23T12:34:56Z",
                TimeUtil.toIso(Instant.parse("2026-11-23T12:34:56Z")));
    }

    @Test
    void eventIdsAreUniqueUuidStrings() {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            String id = TimeUtil.newId();
            assertTrue(ids.add(id), "duplicate event id: " + id);
            assertEquals(id, UUID.fromString(id).toString());
        }
        assertNotEquals(TimeUtil.newId(), TimeUtil.newId());
    }
}
