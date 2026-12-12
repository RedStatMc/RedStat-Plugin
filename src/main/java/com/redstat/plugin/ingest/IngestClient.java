package com.redstat.plugin.ingest;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.redstat.plugin.config.ApiEndpoint;
import com.redstat.plugin.logging.WarningLogger;
import com.redstat.plugin.model.EventBatch;
import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.model.PerformanceBatch;
import com.redstat.plugin.model.PerformanceSample;
import com.redstat.plugin.model.RedstatEvent;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Small ingest client for the three contract endpoints. It verifies the key,
 * posts batches with bounded retries and classifies failures so the sender can
 * decide between buffering and dropping. No exception escapes to the caller.
 *
 * <p>The API key is only ever placed in the {@code X-API-Key} header; it is
 * never logged, included in {@link #lastResult()} or used as a warning reason.
 */
public final class IngestClient {

    /**
     * Classification of a send attempt. Permanent rejections (4xx other than
     * 401/403/429) must not be buffered or retried: the API will reject the same
     * payload forever. Every other failure stays retryable/durable.
     */
    public enum SendOutcome {
        OK,
        RETRYABLE,
        PERMANENT,
        AUTH,
        NO_KEY,
        BAD_URL
    }

    /** Result of {@code GET /v1/ingest/validate}. */
    public record ValidationResult(
            boolean success,
            String reason,
            String serverId,
            String workspaceId,
            String name,
            String platform,
            String plan,
            String status,
            Map<String, Object> limits
    ) {
        static ValidationResult failure(String reason) {
            return new ValidationResult(false, reason, null, null, null, null, null, null, Map.of());
        }
    }

    private final String baseUrl;
    private final HttpTransport transport;
    private final Gson gson;
    private final RetryPolicy retry;
    private final WarningLogger warnings;

    private volatile String key;
    private final AtomicBoolean keyInvalid = new AtomicBoolean(false);
    private final AtomicBoolean invalidWarned = new AtomicBoolean(false);
    private final AtomicBoolean permanentFailure = new AtomicBoolean(false);
    private volatile ValidationResult cachedValidation;
    private volatile String lastResult = "not_attempted";

    /** Production constructor: the endpoint is fixed and cannot be overridden. */
    public IngestClient(String key, HttpTransport transport,
                        RetryPolicy retry, WarningLogger warnings) {
        this(ApiEndpoint.BASE_URL, key, transport, new Gson(), retry, warnings);
    }

    /** Test-only constructor that lets the ingest suite point at a local fake server. */
    IngestClient(String baseUrl, String key, HttpTransport transport,
                 RetryPolicy retry, WarningLogger warnings) {
        this(baseUrl, key, transport, new Gson(), retry, warnings);
    }

    private IngestClient(String baseUrl, String key, HttpTransport transport, Gson gson,
                         RetryPolicy retry, WarningLogger warnings) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.key = key == null ? "" : key.trim();
        this.transport = transport;
        this.gson = gson == null ? new Gson() : gson;
        this.retry = retry == null ? new RetryPolicy(1, 0L) : retry;
        this.warnings = warnings;
    }

    /** Call when the configured key changes: clears the invalid-key latch and cache. */
    public void setKey(String newKey) {
        String normalized = newKey == null ? "" : newKey.trim();
        if (normalized.equals(key)) {
            return;
        }
        key = normalized;
        keyInvalid.set(false);
        invalidWarned.set(false);
        permanentFailure.set(false);
        cachedValidation = null;
        lastResult = "key_changed";
    }

    /** True after a 401/403, until {@link #setKey(String)} is called with a new key. */
    public boolean isKeyInvalid() {
        return keyInvalid.get();
    }

    /**
     * True when the most recent batch was rejected permanently (a 4xx other than
     * 401/403/429). Such a batch must be discarded, not buffered or retried.
     */
    public boolean isPermanentFailure() {
        return permanentFailure.get();
    }

    /** Key-free description of the most recent outcome, for {@code /redstat status}. */
    public String lastResult() {
        return lastResult;
    }

    public RetryPolicy retryPolicy() {
        return retry;
    }

    /**
     * GET {@code /v1/ingest/validate}. A successful result is cached; failures
     * return a reason token ("invalid_key", "missing_key", "network", ...).
     */
    public ValidationResult validateKey() {
        ValidationResult cached = cachedValidation;
        if (cached != null && cached.success()) {
            return cached;
        }
        if (keyInvalid.get()) {
            return ValidationResult.failure("invalid_key");
        }
        if (key == null || key.isBlank()) {
            lastResult = "missing_key";
            return ValidationResult.failure("missing_key");
        }

        try {
            HttpTransport.HttpResponse response =
                    transport.send("GET", url("/v1/ingest/validate"), authHeaders(), null);
            int status = response.status();
            if (status >= 200 && status < 300) {
                ValidationResult parsed = parseValidation(response.body());
                if (parsed != null) {
                    cachedValidation = parsed;
                    lastResult = "validated";
                    return parsed;
                }
                lastResult = "bad_response";
                return ValidationResult.failure("bad_response");
            }
            if (status == 401 || status == 403) {
                markKeyInvalid(status);
                return ValidationResult.failure("invalid_key");
            }
            lastResult = "http_" + status;
            return ValidationResult.failure(lastResult);
        } catch (IOException | RuntimeException e) {
            lastResult = "network";
            return ValidationResult.failure(lastResult);
        }
    }

    /** POST {@code /v1/ingest/events} with the canonical {@code {"events":[...]}} envelope. */
    public boolean sendEvents(List<RedstatEvent> events) {
        return sendEventsOutcome(events) == SendOutcome.OK;
    }

    /** Same as {@link #sendEvents(List)} but keeps the failure classification. */
    public SendOutcome sendEventsOutcome(List<RedstatEvent> events) {
        permanentFailure.set(false);
        if (events == null || events.isEmpty()) {
            return SendOutcome.OK;
        }
        if (!usableKey()) {
            return keyInvalid.get() ? SendOutcome.AUTH : SendOutcome.NO_KEY;
        }
        return postWithRetry("/v1/ingest/events", new EventBatch(events).toJson());
    }

    /** POST {@code /v1/ingest/heartbeat} once per sample (the API takes one sample). */
    public boolean sendHeartbeats(List<HeartbeatSample> samples) {
        return sendHeartbeatsOutcome(samples) == SendOutcome.OK;
    }

    /** Same as {@link #sendHeartbeats(List)} but keeps the failure classification. */
    public SendOutcome sendHeartbeatsOutcome(List<HeartbeatSample> samples) {
        permanentFailure.set(false);
        if (samples == null || samples.isEmpty()) {
            return SendOutcome.OK;
        }
        if (!usableKey()) {
            return keyInvalid.get() ? SendOutcome.AUTH : SendOutcome.NO_KEY;
        }
        boolean anyRequeueable = false;
        boolean anyPermanent = false;
        for (HeartbeatSample sample : samples) {
            if (sample == null) {
                continue;
            }
            if (keyInvalid.get()) {
                anyRequeueable = true;
                break;
            }
            SendOutcome outcome = postWithRetry("/v1/ingest/heartbeat", sample.toJson());
            if (outcome == SendOutcome.OK) {
                continue;
            }
            if (outcome == SendOutcome.PERMANENT) {
                anyPermanent = true;
            } else {
                // Auth, retryable or transport failures must keep the whole batch
                // durable; a retryable sample must never be dropped with a 4xx one.
                anyRequeueable = true;
                if (outcome == SendOutcome.AUTH) {
                    break;
                }
            }
        }
        if (anyRequeueable) {
            return SendOutcome.RETRYABLE;
        }
        return anyPermanent ? SendOutcome.PERMANENT : SendOutcome.OK;
    }

    /** POST {@code /v1/ingest/performance} with the {@code {"samples":[...]}} envelope. */
    public SendOutcome sendPerformance(List<PerformanceSample> samples) {
        if (samples == null || samples.isEmpty()) {
            return SendOutcome.OK;
        }
        return postJson("/v1/ingest/performance", PerformanceBatch.toJson(samples));
    }

    /**
     * Generic authenticated JSON POST for additional ingest endpoints. It uses
     * the same key validation, URL handling, retry policy, classification and
     * rate-limited warnings as events/heartbeats; no transport logic is copied.
     *
     * @param path absolute ingest path starting with {@code /}
     * @param body serialized JSON body
     */
    public SendOutcome postJson(String path, String body) {
        permanentFailure.set(false);
        if (path == null || !path.startsWith("/")) {
            lastResult = "bad_path";
            return SendOutcome.BAD_URL;
        }
        if (!usableKey()) {
            return keyInvalid.get() ? SendOutcome.AUTH : SendOutcome.NO_KEY;
        }
        return postWithRetry(path, body == null ? "" : body);
    }

    private boolean usableKey() {
        if (key == null || key.isBlank()) {
            lastResult = "missing_key";
            return false;
        }
        if (keyInvalid.get()) {
            lastResult = "invalid_key";
            return false;
        }
        return true;
    }

    private SendOutcome postWithRetry(String path, String body) {
        final URI target;
        try {
            target = url(path);
        } catch (RuntimeException e) {
            lastResult = "invalid_base_url";
            warn("ingest.endpoint", "The fixed RedStat API endpoint is invalid; events will be buffered locally");
            return SendOutcome.BAD_URL;
        }
        Map<String, String> headers = jsonHeaders();
        int attempts = retry.maxAttempts();

        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                HttpTransport.HttpResponse response = transport.send("POST", target, headers, body);
                int status = response.status();
                if (status >= 200 && status < 300) {
                    lastResult = "http_" + status;
                    return SendOutcome.OK;
                }
                if (status == 401 || status == 403) {
                    markKeyInvalid(status);
                    return SendOutcome.AUTH;
                }
                String outcome = "http_" + status;
                if (status == 429 || status >= 500) {
                    lastResult = outcome;
                    if (attempt < attempts) {
                        retry.sleepBeforeRetry(attempt);
                        continue;
                    }
                    warn("ingest.send_failed", "Ingest request failed (" + outcome + ") after "
                            + attempts + " attempt(s); events will be buffered locally");
                    return SendOutcome.RETRYABLE;
                }
                // 400/404/405/409/422/...: the payload itself is invalid. Retrying
                // or re-buffering it can never succeed, so mark it terminal.
                lastResult = outcome;
                permanentFailure.set(true);
                warn("ingest.rejected", "Ingest request permanently rejected (" + outcome
                        + "); the payload will be discarded, not buffered or retried");
                return SendOutcome.PERMANENT;
            } catch (IOException | RuntimeException e) {
                lastResult = "network";
                if (attempt < attempts) {
                    retry.sleepBeforeRetry(attempt);
                    continue;
                }
                warn("ingest.send_failed", "Ingest request failed ("
                        + e.getClass().getSimpleName() + ") after " + attempts
                        + " attempt(s); events will be buffered locally");
                return SendOutcome.RETRYABLE;
            }
        }
        return SendOutcome.RETRYABLE;
    }

    private void markKeyInvalid(int status) {
        keyInvalid.set(true);
        cachedValidation = null;
        lastResult = "invalid_key";
        if (invalidWarned.compareAndSet(false, true)) {
            warn("ingest.invalid_key", "API key was rejected (HTTP " + status
                    + "); ingest sends are paused until the key is changed");
        }
    }

    private Map<String, String> authHeaders() {
        return Map.of("X-API-Key", key);
    }

    private Map<String, String> jsonHeaders() {
        return Map.of("X-API-Key", key, "Content-Type", "application/json");
    }

    private URI url(String path) {
        String base = baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.isEmpty()) {
            throw new IllegalArgumentException("empty ingest base URL");
        }
        return URI.create(base + path);
    }

    private ValidationResult parseValidation(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(body);
            if (root == null || !root.isJsonObject()) {
                return null;
            }
            JsonObject data = root.getAsJsonObject().getAsJsonObject("data");
            if (data == null) {
                return null;
            }
            Map<String, Object> limits = Map.of();
            JsonElement limitsElement = data.get("limits");
            if (limitsElement != null && limitsElement.isJsonObject()) {
                Map<String, Object> parsed = gson.fromJson(limitsElement,
                        new TypeToken<Map<String, Object>>() { }.getType());
                if (parsed != null) {
                    limits = parsed;
                }
            }
            return new ValidationResult(true, "ok",
                    stringField(data, "server_id"), stringField(data, "workspace_id"),
                    stringField(data, "name"), stringField(data, "platform"),
                    stringField(data, "plan"), stringField(data, "status"), limits);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String stringField(JsonObject object, String field) {
        JsonElement element = object.get(field);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    private void warn(String reason, String message) {
        if (warnings != null) {
            warnings.warn(reason, message);
        }
    }
}
