package com.redstat.plugin.ingest;

/**
 * Deterministic exponential backoff for retryable ingest failures.
 *
 * <p>Delays are jitter-free so they are reproducible: retry {@code n} (1-based)
 * waits {@code baseDelayMs * 2^(n-1)} milliseconds. No sleep happens in tests:
 * inject a {@link Sleeper} that records the requested delays.
 */
public final class RetryPolicy {

    /** Indirection over {@link Thread#sleep(long)} so tests never block. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(long millis);
    }

    private static final Sleeper THREAD_SLEEPER = millis -> {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    };

    private final int maxAttempts;
    private final long baseDelayMs;
    private final Sleeper sleeper;

    public RetryPolicy(int maxAttempts, long baseDelayMs) {
        this(maxAttempts, baseDelayMs, THREAD_SLEEPER);
    }

    public RetryPolicy(int maxAttempts, long baseDelayMs, Sleeper sleeper) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.baseDelayMs = Math.max(0L, baseDelayMs);
        this.sleeper = sleeper == null ? THREAD_SLEEPER : sleeper;
    }

    /** Total number of attempts, including the first request. */
    public int maxAttempts() {
        return maxAttempts;
    }

    public long baseDelayMs() {
        return baseDelayMs;
    }

    /**
     * Delay before retry number {@code retryNumber} (1 = before the second try).
     * Saturates instead of overflowing for very large retry counts.
     */
    public long delayForRetry(int retryNumber) {
        if (retryNumber <= 1 || baseDelayMs == 0L) {
            return baseDelayMs;
        }
        int shift = Math.min(retryNumber - 1, 62);
        long multiplier = 1L << shift;
        if (baseDelayMs > Long.MAX_VALUE / multiplier) {
            return Long.MAX_VALUE;
        }
        return baseDelayMs * multiplier;
    }

    /**
     * Wait before the next attempt. A no-op when no further attempt exists, so
     * callers cannot accidentally sleep after the final try.
     */
    public void sleepBeforeRetry(int retryNumber) {
        if (retryNumber < 1 || retryNumber >= maxAttempts) {
            return;
        }
        sleeper.sleep(delayForRetry(retryNumber));
    }
}
