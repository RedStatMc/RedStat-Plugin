package com.redstat.plugin.ingest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Map;

/** {@link HttpTransport} backed by the JDK 21 {@link HttpClient}; no extra deps. */
public final class JdkHttpTransport implements HttpTransport {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient client;

    public JdkHttpTransport() {
        // Redirects are intentionally NOT followed: a redirect must never cause
        // the X-API-Key header to be sent to a different host.
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build());
    }

    /** Testable constructor; production code uses the default one. */
    public JdkHttpTransport(HttpClient client) {
        this.client = client;
    }

    @Override
    public HttpResponse send(String method, URI url, Map<String, String> headers, String body) throws IOException {
        HttpRequest.Builder request = HttpRequest.newBuilder(url)
                .timeout(REQUEST_TIMEOUT);
        headers.forEach(request::header);
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.method(method, HttpRequest.BodyPublishers.ofString(body));
        }

        try {
            java.net.http.HttpResponse<String> response =
                    client.send(request.build(), BodyHandlers.ofString());
            return new HttpResponse(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Ingest request interrupted", e);
        }
    }
}
