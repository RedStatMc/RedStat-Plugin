# Plugin B — HTTP / batching / disk buffer — progress

Branch: `plugin-b-http`. No merge into master. Master (with Agent A capture,
Agent C commands/heartbeat and Agent D tests/compat) was merged **into** this
branch so all wiring sets are present and `./gradlew build` covers the combined
tree. The only overlap was the `onDisable()` comment block in
`RedstatPlugin.java`, resolved by keeping both Agent B's disk flush and Agent
C's heartbeat explanation.

## Built

- `ingest/HttpTransport.java` — one-method seam (`send(method,url,headers,body)`)
  plus nested `HttpResponse(int status, String body)` record. No HTTP library in
  the interface, so tests inject a scripted fake.
- `ingest/JdkHttpTransport.java` — `java.net.http.HttpClient` with a 5 s connect
  timeout and a 10 s request timeout. Redirects are deliberately not followed
  so `X-API-Key` can never be sent to a redirected host. `InterruptedException`
  restores the interrupt flag and becomes an `IOException`.
- `ingest/IngestClient.java` — base URL, key, transport, Gson, retry policy.
  - `validateKey()`: `GET /v1/ingest/validate`, parses
    `data.{server_id,workspace_id,name,platform,plan,status,limits}`, caches a
    success, returns a reason token on failure (`invalid_key`, `missing_key`,
    `network`, `http_NNN`, `bad_response`). No exception escapes.
  - `sendEvents(List<RedstatEvent>)`: `POST /v1/ingest/events` with the exact
    `{"events":[...]}` envelope from `new EventBatch(events)`; 2xx means true.
  - `sendHeartbeats(List<HeartbeatSample>)`: one `POST /v1/ingest/heartbeat`
    per sample, as the contract requires.
  - 401/403 set a latched `invalid_key` state (warn once, all later sends
    skipped) until `setKey(...)` sees a different key. 429/5xx/network are
    retried with exponential backoff; other 4xx are terminal. `lastResult()`
    is key-free and intended for `/redstat status`.
- `ingest/RetryPolicy.java` — deterministic, jitter-free delays
  (`base * 2^(n-1)`, saturating shift) and an injectable `Sleeper`, so no test
  ever sleeps. `sleepBeforeRetry` is a no-op after the final attempt.
- `ingest/DiskBuffer.java` — synchronized JSONL append at
  `plugins/Redstat/buffer/events.jsonl`, byte-size cap from
  `buffer.max-size-mb`, oldest-lines-first trimming via atomic rewrite,
  `droppedCount()`, `malformedSkipped()`, `size()`, `byteSize()`. `reload()`
  parses lines strictly (required fields + original `event_id`), requeues into
  `EventQueue.instance()`, skips malformed lines with ONE rate-limited warning,
  then empties the file. I/O failures degrade to warnings, never exceptions.
- `ingest/IngestSender.java` — async timer body. Checks for a missing/invalid
  key *before* draining; drains at most `ingest.batch-size` (clamped to the
  API's 1000 cap) events, POSTs with retry, and only then removes them.
  Terminal failure appends the very same objects (same `event_id`) to the disk
  buffer; if that write fails, they are re-offered to `EventQueue.instance()`.
  Heartbeats are drained and re-queued on failure. Each half is wrapped so a
  runtime exception cannot break the plugin. `drainToDiskBuffer()` gives
  `onDisable()` a no-network, no-sleep flush.
- `RedstatPlugin.java` — additive `// AGENT B` wiring only: constructs
  transport/client/retry/buffer/sender, calls `diskBuffer.reload()`, schedules
  `scheduler.runTimerAsync(sender, ticks, ticks)` with
  `ticks = max(1, flush-interval-seconds * 20)`, validates the key off-thread,
  flushes to disk on disable, and exposes `ingestClient()`, `diskBuffer()`,
  `ingestSender()` getters. Agent A and C lines are kept unchanged.
- Tests (new JUnit 5 classes): `IngestClientTest`, `RetryPolicyTest`,
  `DiskBufferTest`, `IngestSenderTest`, plus `FakeTransport` and
  `WarningCapture` helpers. `./gradlew test --offline`: **39 tests passed** on
  this branch; full `./gradlew build --offline` is green after the master merge
  (all Agent A/C/D tests included).

## Assumed

- The OpenAPI file at `web/docs/openapi.yaml` is authoritative. Event JSON uses
  exactly `type,event_id,player_uuid,session_id,occurred_at,domain?,metadata?`
  and never `ip`; heartbeat uses `online_count` and `occurred_at`; the auth
  header is `X-API-Key`; ingest success is any 2xx (spec documents 202).
- `EventQueue.instance()` / `HeartbeatQueue.instance()` from master are the only
  queues; no queue code was touched. 20 ticks = 1 second.
- Config keys come from the foundation's `ConfigManager`; no config file was
  modified. `buffer.max-size-mb` is interpreted as `value * 1024 * 1024` bytes.
- Reload moves ownership of buffered lines from disk to the in-memory queue and
  truncates the file; the retained `event_id` keeps API dedupe effective if the
  process dies immediately afterwards.
- Heartbeat samples are re-queued (not written to the event JSONL) on terminal
  failure, because the JSONL reload path only reconstructs events.
- `WarningLogger` handles rate limiting; the 401/403 warning has an additional
  once-only latch in `IngestClient`. Warnings and `lastResult()` never contain
  the raw key; the masked helper from `ConfigManager` is used for status.

## Left / not done

- No real HTTP call is exercised by tests: `JdkHttpTransport` is compiled but
  injected fakes are used everywhere. Live endpoint behaviour remains for
  Agent E's server matrix.
- No periodic re-validation after `setKey` beyond the startup check and the
  next 401/403; a `/redstat reload` currently leaves the old key until the next
  sender tick calls `setKey` with the new value (Agent C owns that command).
- `/redstat status` output itself is Agent C's file; this branch only exposes
  getters (`lastResult()`, `diskBuffer()` counters) for future use.
- No daemon, Docker, sleeps, or network in tests; Gradle was run with
  `--offline` from the cached dependency set.
