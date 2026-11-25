# Plugin / backend ingest compatibility — verified 2026-11-25

Goal: prove the plugin talks to the **real** Redstat Web API, not just to the
assumed schema in `web/docs/openapi.yaml`, and fix anything that does not hold.
All work is on branch `plugin-compat`; nothing was merged. The API source and
the web repo were only read, never modified.

## 1. Contract audit (plugin → API)

Every plugin request path was compared with the spec and the live Flask source
(`app/ingest/__init__.py`, `app/ingest/schemas.py`, `app/servers/validate.py`,
`app/servers/key_auth.py`, `app/ingest/tasks.py`, `app/common/domains.py`).

| Item | Spec / real backend | Plugin | Verdict |
| --- | --- | --- | --- |
| Auth header | `apiKeyAuth` → `X-API-Key` (`openapi.yaml:5289-5292`); API also accepts Bearer, but the plugin uses the spec header | `IngestClient.authHeaders()`/`jsonHeaders()` send only `X-API-Key` | match |
| Headers on POST | JSON content body | `Content-Type: application/json` on POST | match |
| Event fields | `type`, `event_id`, `player_uuid`, `session_id`, `occurred_at`, `domain?`, `metadata?` (`EventIn`, `openapi.yaml:4988-5032`); `additionalProperties: false` | `RedstatEvent` uses exactly those `@SerializedName`s; no `ip` field anywhere | match |
| Batch envelope | `{"events":[EventIn...]}`, `additionalProperties: false` | `EventBatch.toJson()` emits exactly `{"events":[...]}` | match |
| `occurred_at` | `format: date-time`; Pydantic converts to naive UTC and rejects >5 min future skew | `TimeUtil.toIso()` uses `DateTimeFormatter.ISO_INSTANT` (`...Z`) | match |
| `player_uuid` | Pydantic `UUID` | canonical hyphenated `UUID.randomUUID().toString()` / capture UUID | match |
| Event type enum | `join`, `quit`, `server_join`, `server_quit`, `switch`, `heartbeat` | production capture only emits `join` and `quit` | match |
| Nullable `domain` | `str | None`, default `null`; non-`join` domains are stripped by `EventIn._scope_domain` | Gson omits null; `join` uses `DomainUtil.normalize`, `quit` uses `null` | match |
| `metadata` | `dict[str, Any]`, default `{}` | empty `Map.of()` for capture; `{}` on the wire | match |
| Heartbeat payload | `{"online_count": int>=0, "occurred_at": datetime|null}` | `HeartbeatSample` posts one sample per request with both fields | match |
| Batch size cap | `INGEST_MAX_BATCH_SIZE` default 1000; backend validates live config | `IngestSender.MAX_BATCH_SIZE = 1000`, configured default 100, clamped | match for default backend; see gap G1 |
| 202 handling | `POST /events` and `/heartbeat` return 202 with `{"data":{accepted,duplicates,failed,errors}}` / `{"data":{"accepted":1}}` | accepts any 2xx, records `lastResult()=http_202` | match (see gap G2) |
| Per-item errors | 202 may include `data.errors` for partially invalid batches | plugin only inspects HTTP status | gap G2 |
| Key validation | `GET /v1/ingest/validate` → `{"data":{server_id, workspace_id, name, platform, plan, status, limits}}` | `parseValidation()` reads exactly those seven fields | match |
| Retry statuses | 401/403 invalid key, 429 rate limit, 5xx server error, 400 validation error | 401/403 latch invalid + one warning; 429/5xx/network bounded exponential retry; other 4xx terminal (fixed, see below) | match after fix |
| Idempotency | unique `(server_id,event_id)` plus SETNX fast path; duplicates still return 202 | `event_id` generated once, preserved through retries and `DiskBuffer` | match, verified by round trip |
| Key prefix | backend `KEY_PREFIX = "sk_"` | plugin never inspects prefixes; fixture uses `sk_test` | match |

### Mismatches / defects found

1. **Permanent 4xx was buffered forever.** Before the fix, a 400 (e.g. a
   malformed batch) returned `false` from `IngestClient`, so `IngestSender`
   appended the *same* invalid events to `DiskBuffer`; on every later flush it
   re-sent them, got 400 again and re-buffered them. The warning even said
   "events will be buffered locally", which was misleading.
2. **Stale assumption.** `docs/ASSUMPTIONS.md` said the plugin sends the raw
   vhost so the API can normalize it; the actual capture path already normalizes
   with `DomainUtil.normalize`. Updated to the real behaviour.
3. No mismatch was found in JSON field names, envelope, timestamps, UUIDs,
   headers, heartbeat shape, 202 handling, validate parsing or dedupe.

## 2. Fix (plugin side only)

- `src/main/java/com/redstat/plugin/ingest/IngestClient.java`
  - New `SendOutcome` enum (`OK`, `RETRYABLE`, `PERMANENT`, `AUTH`, `NO_KEY`,
    `BAD_URL`) and `sendEventsOutcome`/`sendHeartbeatsOutcome` alongside the
    existing boolean `sendEvents`/`sendHeartbeats` API.
  - Any 4xx **other than 401/403/429** sets `permanentFailure`, returns
    `PERMANENT` without retries, and warns once per window with the text
    "Ingest request permanently rejected (http_NNN); the payload will be
    discarded, not buffered or retried".
  - 401/403 still return `AUTH`; 429/5xx/network still retry with exponential
    backoff and return `RETRYABLE`; a mixed heartbeat batch returns `RETRYABLE`
    so a retryable sample is never dropped alongside a 400 one.
  - The latch is cleared at the start of each batch and by `setKey()`; 401/403
    still buffer so rotating the key can recover.
- `src/main/java/com/redstat/plugin/ingest/IngestSender.java`
  - Uses the classified outcome: `OK` → nothing; `PERMANENT` → drop the batch
    with a rate-limited `ingest.permanent_rejection` /
    `ingest.heartbeat_rejected` warning; everything else → existing disk-buffer
    or in-memory requeue behaviour. Retryable failures are never dropped.
- `docs/ASSUMPTIONS.md`: records the `sk_` prefix, client-side domain
  normalization, terminal-4xx decision and the guarded integration check.

### Unit tests added

- `IngestClientTest`: `permanent4xxIsTerminalClearedBySuccessAndNeverBufferedForever`,
  `retryableFailuresAreNeverMarkedPermanent`, `changingKeyClearsPermanentFailureLatch`,
  `heartbeatsOn400AreTerminalAndMixedBatchesStayRetryable`.
- `IngestSenderTest`: `permanent4xxIsDiscardedNotBufferedAndWarnsOncePerWindow`
  (3 consecutive 400s → 3 requests, 0 buffered, exactly 1 client warning and 1
  discard warning in a 60 s window, key not latched invalid),
  `retryableFailureAfterPermanentOneStillBuffersBatch` (503 still buffers),
  `heartbeat400IsDiscardedNotRequeued`.

All existing ingest tests still pass unchanged.

## 3. Repeatable integration check

- `scripts/compat_api.py` — imported the API's own modules through its `.venv`,
  set `APP_ENV=test` with a temp `TEST_DATABASE_URL`, called `db.create_all()`,
  seeded `User` → `Workspace` → `Server` → `ApiKey` through the SQLAlchemy
  models and `hash_token("sk_test")` (**no raw SQL strings**), served the real
  Flask app on a free localhost port with a temp SQLite file, wrote the
  plaintext key to `key.txt` (mode 0600) and `env.sh`, then stopped on SIGTERM.
  Its `verify` subcommand reads rows back through `RawEvent`/`Domain`/
  `Heartbeat`/`ApiKey` models and asserts the expectations below.
- `src/test/java/com/redstat/plugin/ingest/ApiCompatibilityIT.java` — guarded by
  `@EnabledIfEnvironmentVariables(REDSTAT_COMPAT_BASE_URL, REDSTAT_COMPAT_KEY)`,
  so `./gradlew build` skips it. Uses the real `JdkHttpTransport` +
  `IngestClient` + `RedstatEvent`/`HeartbeatSample` records: `validateKey()`,
  `sendEvents()` with join+quit (raw vhost `Vote-Site.Example.COM:25565.` on the
  join, normalized via `DomainUtil.normalize`; raw value on the quit to confirm
  the API strips it), `sendHeartbeats()` with counts 3 and 7, then resends the
  same two event IDs. Writes a key-free report to `REDSTAT_COMPAT_REPORT`.
- `scripts/compat_check.sh` — starts the helper, reads the key from the private
  file into an env var (never echoed), runs the Gradle test with
  `--offline --no-daemon --rerun-tasks`, prints the report, runs the model
  verifier, and always stops the helper and removes the temp directory.

No Docker, containers or external services were used. Seed data is deterministic
`sk_test` (the backend's `sk_` prefix); historical `rsk_test` references in
`docs/progress/plugin-E.md` were left untouched as evidence.

## 4. Evidence from the green run (2026-11-25)

`./scripts/compat_check.sh` → `Compatibility check PASSED`.

Java report (no secrets):

```
validate_result=ok
validate_server_id=e89f1498-9195-4b0d-8a1b-5d1cf778a7e6
validate_workspace_id=b52cd1ed-b328-4d57-88fb-cd65d4b06c03
validate_name=Compat server
validate_platform=minecraft
validate_plan=free
validate_status=active
raw_domain=Vote-Site.Example.COM:25565.
normalized_domain=vote-site.example.com
event_ids=compat-join-0001,compat-quit-0001
heartbeat_counts=3,7
events_first=http_202
events_second=http_202
heartbeats=http_202
```

API model verification (JSON, abridged to the asserted fields):

```
backend_key_prefix = "sk_";  stored_key_prefix = "sk_test";  api_key_rows = 1
raw_event_count = 2
  compat-join-0001 / join / domain = "vote-site.example.com"
  compat-quit-0001 / quit / domain = null
domain_rows = ["vote-site.example.com"]        # 1 Domain row
heartbeat_count = 2;  online_counts = [3, 7]
VERIFY OK: raw events, domain, heartbeats and dedupe all match
```

Interpretation:

- `validateKey()` parsed all seven fields from the real `{"data":...}` envelope.
- The first and second batch posts and both heartbeat posts returned **HTTP 202**
  (`lastResult=http_202`).
- The raw vhost `Vote-Site.Example.COM:25565.` arrived in `RawEvent.domain` as
  `vote-site.example.com`, and exactly one normalized `Domain` row exists.
- The quit event's domain is `null`, matching the API's join-only scoping.
- Resending the same two `event_id`s left `raw_event_count = 2` (no duplicates),
  proving idempotency end to end.
- No API key appeared in the Java report, warnings or shell output; the key file
  and SQLite DB lived only in the temporary directory, which was removed.

## 5. Verification commands

- `./gradlew build --offline --no-daemon` — green (all unit tests; IT skipped
  by the env guard).
- `./scripts/compat_check.sh` — green, including the real round trip and the
  model-based verification.
- `ps`/`ls` after the run — no leftover Flask helper process or work directory.

## 6. Remaining gaps

- **G1 — configured batch cap.** The plugin clamps to the API default 1000, but
  `GET /v1/ingest/validate`'s `limits` does not expose
  `INGEST_MAX_BATCH_SIZE`. A backend deployed with a lower cap would return a
  permanent 400 (now discarded with a warning, not looped). Fixing this needs an
  API response change, which is out of scope for this plugin-only worktree.
- **G2 — per-item errors.** A 202 may carry `data.failed > 0` and
  `data.errors[]`; the plugin does not parse these, so an invalid event generated
  by a future capture path could be silently considered delivered. All
  current plugin-generated events are valid by construction. Could be addressed
  by parsing `data.failed` in `IngestClient` and logging/queuing rejected items.
- **G3 — dedupe scope.** The API's fast-path dedupe is in-memory/Redis with a
  24 h TTL; the unique DB constraint is the durable guarantee. Our resend was in
  the same process. No test covers dedupe after a full API restart, though the
  DB constraint makes duplicate rows impossible.
- **G4 — heartbeat idempotency.** Heartbeats have no `event_id`; a retry after
  an ambiguous network failure can create an extra sample. Out of scope here;
  the plugin keeps retry counts and payloads unchanged.
- **G5 — other event types.** `server_join`, `server_quit`, `switch` and
  `heartbeat` events are accepted by the API but are not produced by this
  plugin; they were not exercised in the round trip.
