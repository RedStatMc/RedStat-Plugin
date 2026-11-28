package com.redstat.plugin.performance;

/**
 * Platform tick source. Implementations never throw and never invent values:
 * a missing or unsupported API produces an unavailable {@link TickReading}.
 */
public interface PerformanceProvider {

    /** Stable lowercase platform token: {@code paper} or {@code folia}. */
    String platform();

    /** Reads the current tick/region values defensively. */
    TickReading read();
}
