# Assumptions — Redstat Plugin phase 1

## Contract source

- `../web/docs/openapi.yaml` is authoritative. Where this brief and the spec
  differ, the spec wins. No conflict was found in the ingest contract.
  Compatibility with the *live* backend was verified on 2026-11-25 (see
  `docs/progress/plugin-compat.md`), not just against the spec.
- Canonical key header is **`X-API-Key`** (the API also accepts a Bearer header,
  but the plugin sends the spec's header).
- The backend emits ingest keys with prefix **`sk_`** (`KEY_PREFIX` in
  `app/servers/key_auth.py`). The plugin never validates or branches on a key
  prefix; the compatibility fixture therefore uses the deterministic `sk_test`.
- `domain` is nullable and only meaningful on `join`; it is a virtual host from
  the handshake. **Decision (supersedes the earlier "send raw" wording):** the
  plugin normalizes the vhost client-side with `DomainUtil.normalize` (mirroring
  the API's `app.common.domains.normalize_domain`) and sends that value. The API
  normalizes again when it creates a `Domain` row, and its `EventIn` validator
  strips `domain` from every non-`join` event.
- `ip` is a new optional canonical `EventIn` field (`@SerializedName("ip")`),
  join-only and omitted by Gson when null. It is read from the player's socket
  address, never from the handshake hostname, and never logged.
- `occurred_at` is an ISO-8601 UTC timestamp. `event_id` is a unique UUID per
  event, generated once at capture time and retained across retries and disk
  buffering so the API's dedupe works.
- `INGEST_MAX_BATCH_SIZE` defaults to 1000; the plugin uses a smaller configurable
  batch size (default 100), clamps to 1000 and never exceeds the API cap.
  The `/v1/ingest/validate` `limits` object does not advertise the batch cap, so
  a backend configured below 1000 cannot be discovered by the plugin (remaining
  gap, documented in `docs/progress/plugin-compat.md`).

## Compatibility

- Java 21 is the plugin's bytecode target (toolchain and `--release 21`); the
  plugin itself requires nothing newer. Paper/Folia **server jars** for 26.x
  require a Java 25 JVM to start, which is a server-runtime requirement, not a
  plugin requirement — Java 21 bytecode runs on Java 25. Where no Java 25 runtime
  is available for integration testing, those rows stay `untested` rather than
  being marked passing.
- **Verified on 2026-11-23:** a Java 25 runtime was available
  (`/usr/lib/jvm/java-25-openjdk-arm64`, arm64) and Paper 26.3 build 259 ran on
  it with the Java 21 shaded jar: plugin enable, `/redstat status`, clean stop,
  restart and synthetic join/quit all passed, with no API-level incompatibility.
  "Java 21 bytecode" therefore remains the build target, but it is **not** the
  maximum runtime: Java 25 servers are usable for at least that build. Other
  26.x versions were not run and remain `untested`.
- PaperMC's API v2 is sunset (HTTP 410 as of 2026-11-23). The support matrix uses
  the official replacement, the Fill v3 API (`https://fill.papermc.io/v3`), and
  lists only versions/jars the API actually publishes; `1.21.2` is not published
  and is therefore absent.
- Folia detection is by presence of the Folia regionised-server class at enable
  time. Folia schedulers are invoked reflectively so the shaded jar compiles
  against Paper API only and has no hard Folia dependency. On Folia the Bukkit
  scheduler is never called.
- Paper forks that expose the standard Bukkit/Paper APIs are treated as Bukkit
  servers unless they expose the Folia class.
- Support matrix versions are taken from PaperMC's API; Folia builds are listed
  only where PaperMC actually publishes them. Versions with no build are marked
  unsupported rather than assumed present.

## Runtime behaviour

- Event listeners only validate, normalize and enqueue to an in-memory queue.
  No network calls, sleeps, disk writes or world mutation in the event thread.
- Failures (bad key, API down, full disk) never disable the plugin: they degrade
  to disk buffering with rate-limited warnings. The plugin never blocks or
  crashes the server because of telemetry.
- **Decision:** a permanent 4xx (any 4xx other than 401/403/429) is terminal —
  the same payload will always be rejected. It is discarded with a rate-limited
  warning, never retried and never re-buffered. 401/403 latch the key as invalid
  (still buffered so a key rotation can recover), and 429/5xx/network/transport
  failures remain retryable with bounded exponential backoff and disk buffering.
- Warning logs are rate-limited (at most one per configurable window per reason).
  The API key is stored in `config.yml` with the tightest permissions the platform
  allows, and is never printed in full in logs or `/redstat status` (a short
  masked prefix only).
- Disk buffer has a hard size cap; when full, the oldest events are dropped first
  and a rate-limited warning is emitted. Dropped events are counted and reported
  in `/redstat status`.
- **Reversed decision (2026-11-26):** the earlier "never capture IP" rule no
  longer applies. With `capture.ip=true` (default), the join listener reads
  only `player.getAddress()` → `InetSocketAddress.getAddress().getHostAddress()`
  and attaches the resulting IP to the join event's canonical `ip` field for
  country attribution. It is never logged, never placed in metadata and is
  always null on quit events. Setting `capture.ip=false` omits the field
  entirely. Chat content and inventory data are still never captured.
- The IP is visible in RedStatMc only to workspace owners/admins; other roles
  see country but not IP. No third-party geolocation service is called by the
  plugin; the API resolves country from the IP if a local GeoIP database is
  configured.

## Testing

- Unit tests use the Paper/Folia API stubs available to Gradle (MockBukkit or a
  minimal test harness); no real server is required for `./gradlew build`.
- `ApiCompatibilityIT` is guarded by `REDSTAT_COMPAT_BASE_URL` and
  `REDSTAT_COMPAT_KEY`, so a normal build skips it. `scripts/compat_check.sh`
  starts the real Flask API with a temp SQLite DB and a `sk_` test key, runs the
  test, verifies rows through the API's models and stops/removes everything.
- Real-server integration testing is best-effort and recorded honestly: versions
  the integration agent cannot run are marked **untested**, never passing.
