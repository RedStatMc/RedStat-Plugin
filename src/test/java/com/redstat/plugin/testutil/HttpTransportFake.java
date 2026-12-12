package com.redstat.plugin.testutil;

import java.util.Map;

/**
 * Shape-only fake for the HTTP transport that Agent B will add in
 * {@code com.redstat.plugin.ingest}. This file intentionally lives in
 * {@code testutil} and has no dependency on Agent B's package, so Agent D's
 * branch compiles while {@code .ingest} does not exist yet.
 *
 * <p>Agent B should either implement this interface in its transport (preferred:
 * it keeps tests free of a real HTTP client) or provide an adapter with the same
 * four-argument signature. The contract mirrors the ingest spec:
 *
 * <pre>{@code
 * send("POST", "https://api.redstats.pro/v1/ingest/events",
 *      Map.of("X-API-Key", "sk-test", "Content-Type", "application/json"),
 *      "{\"events\":[]}");
 * }</pre>
 *
 * <p>Headers are exact (case-sensitive) names as they should appear on the
 * wire; the canonical key header is {@code X-API-Key}. The response carries an
 * HTTP status and a body string, enough to exercise retry/backoff decisions
 * (e.g. 429/5xx) and to assert serialized request bodies without a network.
 *
 * <p>Suggested adoption after merge: add a recording implementation in Agent B's
 * own test suite that stores every call and returns queued {@link Response}s,
 * then assert on {@code method}, {@code url}, the {@code X-API-Key} header and
 * the JSON body. Do not put the real API key in the fake.
 */
public interface HttpTransportFake {

    /** Perform one logical request; never performs real I/O in tests. */
    Response send(String method, String url, Map<String, String> headers, String body);

    /** Minimal HTTP response value type, independent of Agent B's own models. */
    record Response(int status, String body) {

        public boolean isSuccess() {
            return status >= 200 && status < 300;
        }
    }
}
