# Changelog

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

Tested versions (to be filled in by the compatibility agent in
`docs/SUPPORT_MATRIX.md`; untested versions are not claimed as supported):

- Paper 1.21.4 — _pending_
- Folia 1.21.4 — _pending_
- Other Paper forks / versions — _untested_
