# Changelog

## Unreleased

- The RedStat API endpoint is now hardcoded to `https://api.redstats.pro`.
  `api.base-url` is no longer a configuration option; existing config files are
  migrated by removing the obsolete key on load. Status output shows the fixed
  endpoint instead of a config value.
- Added `/redstat update`: check the official GitHub Releases for a newer
  stable release, download the shaded plugin jar, validate it and install it
  with a backup. Requires `redstat.update` or `redstat.admin`; a full server
  restart is required to load the new jar. Failed checks/downloads/validation
  and locked-file replacements leave the installed jar intact.

## 1.2.7

- Join events now include the player's current in-game name in `player_name`,
  so the dashboard can show a username alongside the UUID. The name is
  join-only, trimmed and capped at 64 characters; it is never logged, never
  placed in metadata and never sent on quit events.
- Disk-buffered joins preserve the name across retries.

## 1.2.6

- Buffered telemetry now retries automatically every 60 seconds after a
  transient API outage, instead of waiting for a restart or `/redstat dump`.
  Retries reuse the original `event_id`, so the API still deduplicates them.
  The live queue keeps priority; the disk buffer is only re-read while both
  live queues are empty.

## 1.2.5

- Added `/redstat dump`: reload/push the disk-buffered events, flush every queued
event/heartbeat and immediately collect+send all enabled performance sections.
  Runs off the tick thread; safe on Paper and Folia; never prints keys or player data.

## 1.2.4

- Fixed the canonical performance payload: spike counters now map from the
  sampler's `spike_*` keys, out-of-range metrics are omitted, unavailable
  sections are not sent as empty/zero data, and top-level `availability`
  reflects the collected sections instead of always reporting healthy.
- Performance sends are serialized so a slow request and a timer/flush cannot
  post the same batch twice; the configured API key is re-read on every send.
- Advanced world/entity/chunk collection is not scheduled on Folia and
  `runOnRegion` rejects global-region cross-region reads explicitly.

## 1.2.3

- Fixed a Paper `AsyncCatcher` threading violation: world/entity/chunk reads
  (`Chunk getEntities`, etc.) no longer run on async workers. Added
  `Scheduler.runOnRegion(...)`; advanced world/entity/chunk collection runs on
  the Paper main thread. On Folia those cross-region reads stay unavailable
  (never performed on the global region). No entity/world state is read from
  `CraftAsyncTask`.

## 1.2.2

- Sends an initial performance sample immediately on startup (collect once +
  send right after `start()`), then continues on the configured intervals.
  Safe on Paper/Folia; best-effort; never blocks the tick thread.

## 1.2.1

- Fixed a payload mismatch: performance samples now emit exactly the strict
  `POST /v1/ingest/performance` schema (`occurred_at`, top-level
  `platform`/`scope`, canonical `mspt_*`, `*_mb`, `cpu_*`, `gc`, `player`
  `online`/`max`, `availability`, no `server`/`timestamp`/`world`/`entities`/
  `chunks`, no in-section `available`/`reason`, no provider extras). Performance
  telemetry now reaches the dashboard on servers connected for normal ingest.

## 1.2.0

- Added a dedicated performance telemetry subsystem: bounded tick sampling with
  P50/P95/P99 and spike counters, JVM memory/CPU and GC deltas, configurable
  world/entity/chunk collection, and batched transmission over the existing
  authenticated, retried HTTP transport.
- Paper uses official TPS/tick-time APIs. Folia uses region TPS where supported
  and never fabricates a global TPS/MSPT. Advanced collection is opt-in and
  scheduled off the tick thread; unsupported metrics are omitted with an
  explicit reason.
- Adds `/redstat performance` status and new `performance.*` config keys.
- Requires the updated web API that accepts `POST /v1/ingest/performance`.
  No real-server benchmark is claimed; see `docs/SUPPORT_MATRIX.md`.

## 1.1.0

- Join events may now include the player's connection address when
  `capture.ip=true` (default). The API uses it only for country attribution;
  it is never logged and is visible only to workspace owners/admins.
- `RedstatEvent.toJson()` omits the address for quit events and when capture is
  disabled; the disk buffer preserves it across retries.
- Requires the updated web API that accepts the `ip` field.

## 1.0.1

- Compatibility verified against the live web API with a repeatable check
  (`scripts/compat_check.sh`): validate, events with normalized domain,
  heartbeats, restart-equivalent resend and idempotent event IDs.
- Fixed permanent 4xx responses being retried and re-buffered forever. They are
  now terminal with a rate-limited warning; 401/403 still latch the key and
  buffer, and 429/5xx/network failures still retry with backoff.
- Documented client-side domain normalization and the `sk_` API key prefix.

## 1.0.0

First release of the plugin foundation.

- Gradle 8.10.2 wrapper, Kotlin DSL, Java 21 toolchain, UTF-8.
- Shaded jar at `build/libs/redstat-1.0.0-all.jar` with relocated Gson.
- `plugin.yml` with `folia-supported: true` and filtered version.
- Config loading with typed getters and best-effort `rw-------` permissions.
- Rate-limited warning logger and server-agnostic scheduler abstraction.
- Immutable `RedstatEvent`, `HeartbeatSample` and `EventBatch` models matching
  the ingest contract (no IP/chat/inventory fields).
- Unit tests for config, warnings, time/IDs, JSON shapes and scheduler detection.

Real-server integration results (2026-11-23; Folia re-verified 2026-11-24 after
fix commit `66f926a`; see `docs/progress/plugin-E.md` and
`docs/SUPPORT_MATRIX.md`; untested versions are not claimed as supported):

- Paper 1.21.4 build 232 — passing (load, restart, synthetic join/quit with
  vhost; Java 21)
- Paper 1.21.11 build 132 — passing (load, restart, synthetic join/quit with
  vhost; Java 21)
- Paper 26.3 build 259 — passing (load, restart, synthetic join/quit with vhost;
  Java 25 runtime, Java 21 bytecode)
- Folia 1.21.8 build 6 — passing after fix `66f926a` (load, restart, synthetic
  join/quit with vhost; Java 21). Originally failed with a Folia scheduler
  reflection `NoSuchMethodException` and disabled timers; re-run with the fixed
  jar showed no ERROR/stack trace, `heartbeats=2` and buffered join/quit events
  with a normal `buffer.max-size-mb: 8` (also confirming the MB-to-bytes fix).
- All other Paper/Folia versions, Paper forks and pre-release/RC builds —
  untested; none are claimed as passing.
