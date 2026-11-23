package com.redstat.plugin.ingest;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Scripted {@link HttpTransport}: no sockets, full request visibility. */
final class FakeTransport implements HttpTransport {

    record Request(String method, URI url, Map<String, String> headers, String body) {
    }

    private final Deque<Object> scripted = new ArrayDeque<>();
    private final List<Request> requests = new ArrayList<>();
    private Runnable onSend = () -> { };

    FakeTransport onSend(Runnable hook) {
        this.onSend = hook;
        return this;
    }

    FakeTransport respond(HttpResponse... responses) {
        for (HttpResponse response : responses) {
            scripted.addLast(response);
        }
        return this;
    }

    FakeTransport fail(IOException... failures) {
        for (IOException failure : failures) {
            scripted.addLast(failure);
        }
        return this;
    }

    @Override
    public HttpResponse send(String method, URI url, Map<String, String> headers, String body)
            throws IOException {
        requests.add(new Request(method, url, Map.copyOf(headers), body));
        onSend.run();
        if (scripted.isEmpty()) {
            return new HttpResponse(202, "{\"data\":{}}");
        }
        Object next = scripted.removeFirst();
        if (next instanceof HttpResponse response) {
            return response;
        }
        if (next instanceof IOException failure) {
            throw failure;
        }
        throw new IllegalStateException("Unknown scripted outcome: " + next);
    }

    List<Request> requests() {
        return List.copyOf(requests);
    }

    Request request(int index) {
        return requests.get(index);
    }

    int requestCount() {
        return requests.size();
    }
}
