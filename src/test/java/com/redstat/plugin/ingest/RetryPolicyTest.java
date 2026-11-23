package com.redstat.plugin.ingest;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RetryPolicyTest {

    @Test
    void delaysAreExponentialJitterFreeAndDeterministic() {
        List<Long> slept = new ArrayList<>();
        RetryPolicy policy = new RetryPolicy(4, 250L, slept::add);

        assertEquals(4, policy.maxAttempts());
        assertEquals(250L, policy.baseDelayMs());
        assertEquals(250L, policy.delayForRetry(1));
        assertEquals(500L, policy.delayForRetry(2));
        assertEquals(1000L, policy.delayForRetry(3));

        for (int retry = 1; retry < policy.maxAttempts(); retry++) {
            policy.sleepBeforeRetry(retry);
        }
        assertEquals(List.of(250L, 500L, 1000L), slept);
    }

    @Test
    void singleAttemptNeverSleeps() {
        List<Long> slept = new ArrayList<>();
        RetryPolicy policy = new RetryPolicy(1, 500L, slept::add);

        policy.sleepBeforeRetry(1);
        assertEquals(List.of(), slept);
    }

    @Test
    void zeroBaseDelayDoesNotOverflow() {
        RetryPolicy policy = new RetryPolicy(10, 0L, millis -> { });
        assertEquals(0L, policy.delayForRetry(40));
        assertEquals(1L << 62, new RetryPolicy(99, 1L, millis -> { }).delayForRetry(70));
    }
}
