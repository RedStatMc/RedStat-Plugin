# Changelog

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
