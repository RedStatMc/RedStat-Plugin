package com.redstat.plugin.ingest;

import java.io.IOException;
import java.net.URI;
import java.util.Map;

/**
 * Minimal HTTP seam so ingest code can be tested without a network.
 *
 * <p>Implementations must never log request headers (they contain the API key).
 */
@FunctionalInterface
public interface HttpTransport {

    /** Status code plus response body. The body is empty when there is none. */
    record HttpResponse(int status, String body) {
    }

    /**
     * Send one request.
     *
     * @param method  {@code GET} or {@code POST}
     * @param url     absolute target URI
     * @param headers request headers, including {@code X-API-Key}
     * @param body    JSON body, or {@code null} when the request has no body
     * @return the response; never {@code null}
     * @throws IOException on connection/timeout failures
     */
    HttpResponse send(String method, URI url, Map<String, String> headers, String body) throws IOException;
}
