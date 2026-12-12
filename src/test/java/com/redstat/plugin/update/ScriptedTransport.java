package com.redstat.plugin.update;

import com.redstat.plugin.ingest.HttpTransport;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Scripted HTTP seam for GitHub release tests. No sockets are used. */
final class ScriptedTransport implements HttpTransport {

    record Request(String method, URI url, Map<String, String> headers, String body) {
    }

    private final Deque<Object> scripted = new ArrayDeque<>();
    private final List<Request> requests = new ArrayList<>();

    ScriptedTransport respond(HttpResponse... responses) {
        for (HttpResponse response : responses) {
            scripted.addLast(response);
        }
        return this;
    }

    ScriptedTransport fail(IOException... failures) {
        for (IOException failure : failures) {
            scripted.addLast(failure);
        }
        return this;
    }

    @Override
    public HttpResponse send(String method, URI url, Map<String, String> headers, String body)
            throws IOException {
        requests.add(new Request(method, url, Map.copyOf(headers), body));
        if (scripted.isEmpty()) {
            return new HttpResponse(500, "{}");
        }
        Object next = scripted.removeFirst();
        if (next instanceof HttpResponse response) {
            return response;
        }
        throw (IOException) next;
    }

    Request request(int index) {
        return requests.get(index);
    }

    int requestCount() {
        return requests.size();
    }
}
