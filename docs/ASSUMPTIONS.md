# Assumptions — Redstat Plugin phase 1

## Contract source

- `../web/docs/openapi.yaml` is authoritative. Where this brief and the spec
  differ, the spec wins. No conflict was found in the ingest contract.
- Canonical key header is **`X-API-Key`** (the API also accepts a Bearer header,
  but the plugin sends the spec's header).
- `domain` is nullable and only meaningful on `join`; it is a virtual host from
  the handshake. It is normalized server-side too, but the plugin sends the raw
  value so the API can apply its own normalization.
- `occurred_at` is an ISO-8601 UTC timestamp. `event_id` is a unique UUID per
  event, generated once at capture time and retained across retries and disk
  buffering so the API's dedupe works.
- `INGEST_MAX_BATCH_SIZE` defaults to 1000; the plugin uses a smaller configurable
  batch size (default 100) and never exceeds the API cap.

## Compatibility

- Java 21 is the minimum and maximum target runtime.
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
- Warning logs are rate-limited (at most one per configurable window per reason).
  The API key is stored in `config.yml` with the tightest permissions the platform
  allows, and is never printed in full in logs or `/redstat status` (a short
  masked prefix only).
- Disk buffer has a hard size cap; when full, the oldest events are dropped first
  and a rate-limited warning is emitted. Dropped events are counted and reported
  in `/redstat status`.
- No IP addresses, chat content or inventory data are ever captured.

## Testing

- Unit tests use the Paper/Folia API stubs available to Gradle (MockBukkit or a
  minimal test harness); no real server is required for `./gradlew build`.
- Real-server integration testing is best-effort and recorded honestly: versions
  the integration agent cannot run are marked **untested**, never passing.
