package com.redstat.plugin.config;

/**
 * The single, fixed RedStat API endpoint. The endpoint is intentionally not
 * configurable: every install reports to the same service, so there is no
 * config key, command or constructor exposed to server owners that can redirect
 * telemetry somewhere else.
 */
public final class ApiEndpoint {

    /** Canonical RedStat ingest API base URL. */
    public static final String BASE_URL = "https://api.redstats.pro";

    private ApiEndpoint() {
    }
}
