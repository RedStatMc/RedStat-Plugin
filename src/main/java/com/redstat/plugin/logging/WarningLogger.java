package com.redstat.plugin.logging;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * Rate-limited warnings. Each distinct reason is emitted at most once per
 * configurable window, so a broken API key or an unreachable endpoint cannot
 * flood the console.
 *
 * <p>The API key is never passed as a reason or message.
 */
public final class WarningLogger {

    private static final String PREFIX = "[Redstat] ";

    private final Logger logger;
    private final long windowMillis;
    private final LongSupplier clockMillis;
    private final Map<String, Long> lastWarned = new ConcurrentHashMap<>();

    public WarningLogger(Logger logger, long rateLimitSeconds) {
        this(logger, rateLimitSeconds, System::currentTimeMillis);
    }

    /** Testable constructor: {@code clockMillis} supplies "now" in epoch milliseconds. */
    public WarningLogger(Logger logger, long rateLimitSeconds, LongSupplier clockMillis) {
        this.logger = logger;
        this.windowMillis = Math.max(0L, rateLimitSeconds) * 1000L;
        this.clockMillis = clockMillis;
    }

    /** Emit {@code message} unless the same {@code reason} was emitted recently. */
    public void warn(String reason, String message) {
        long now = clockMillis.getAsLong();
        boolean[] emit = {false};
        lastWarned.compute(reason, (key, previous) -> {
            if (previous != null && now - previous < windowMillis) {
                return previous;
            }
            emit[0] = true;
            return now;
        });
        if (emit[0]) {
            logger.warning(PREFIX + message);
        }
    }

    /** Convenience overload where the reason is also the message. */
    public void warn(String reason) {
        warn(reason, reason);
    }

    /** Clears all rate-limit state (used by tests and config reloads). */
    public void reset() {
        lastWarned.clear();
    }
}
