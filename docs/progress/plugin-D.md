# Plugin D — tests & compatibility — progress

Branch: `plugin-d-tests`. No merges performed. Scope: new tests under
`src/test/java/com/redstat/plugin/**` and one new main class under
`src/main/java/com/redstat/plugin/compat/**`. No existing foundation test or
main source outside `compat/` was modified. A/B/C classes were not imported.

## Build status

`./gradlew clean build --offline` → **BUILD SUCCESSFUL**, 45 tests passed
(13 foundation tests + 32 new tests), shaded jar produced. No Docker, real
server, external service or network access was used.

## What was built

### Compatibility layer (the only main-source addition)

`com.redstat.plugin.compat.CompatibilityReport` is a small immutable snapshot
for startup logging and a future `/redstat status`. It never calls Bukkit at
construction: the caller passes in the string from `Bukkit.getBukkitVersion()`
(or uses `fromBukkitVersion(...)`). The only static lookup is
`SchedulerFactory.isFolia()`, which is a class-presence check, not a Bukkit
call.

Fields/API: `javaVersion()`, `isFolia()`, `minecraftVersion()`, `supported()`,
`summary()`; helpers `javaMajor(String)`, `normalizeMinecraftVersion(String)`,
`isKnownMinecraftVersion(String)`. `summary()` is a single key-free line:
`Redstat compatibility: java=..., minecraft=..., folia=..., supported=...`.

`supported` is a **static compatibility gate**, not an integration-test pass
claim: Java major >= 21 plus a version in the released-version allowlist taken
from `docs/SUPPORT_MATRIX.md` (`1.21` … `1.21.11`, `26.1.1` … `26.3`).
Pre-release/RC strings and the never-published `1.21.2` are excluded, following
the matrix's own guidance.

### Tests added

| Test class | Coverage |
| --- | --- |
| `queue/EventQueueTest` (6) | FIFO order, `drain(max)` limits and remainder, full-queue rejection incrementing `droppedCount`, null rejection, 6 producer threads × 300 events with no losses/duplicates, `clear()` |
| `queue/HeartbeatQueueTest` (4) | offer/drain FIFO, `drain(max)`, capacity rejection and `clear()`, null rejection |
| `config/ConfigManagerRoundTripTest` (3) | real set → save → reload through a temporary `config.yml`, masked key never contains the full key or its tail (plus `<unset>` cases), defaults persisted and named getters reading from disk, POSIX `rw-------` when available |
| `logging/WarningLoggerBehaviorTest` (5) | independent/interleaved reasons, exact window boundary (9999 ms suppressed / 10000 ms emitted), `reset()` clearing all reasons, zero-second window, key-free formatted output |
| `model/ModelJsonTest` (7) | exact snake_case key sets for event/batch/heartbeat, nullable domain, Gson parse-back equality for all three models, no `ip`/`chat`/`inventory`/address/message/item fields anywhere, invalid heartbeat values |
| `compat/SchedulerCompatibilityTest` (3) | non-null `SchedulerFactory.detect(...)` with all three `Scheduler` interface methods present on the concrete class, Folia marker absent on the test classpath so `isFolia()` is false, report summary contains the Java version and no secret-like content |
| `compat/CompatibilityReportTest` (4) | Java 21/25 vs 17/1.8, Java 21 bytecode on a 26.x server reported supported, allowlist excludes `1.21.2`/RCs, Bukkit version-string normalization |
| `SupportMatrixTest` (1) | reads `docs/SUPPORT_MATRIX.md` from the repo root and asserts rows for `1.21` and `26.3` plus a dedicated Folia column |

The concurrency test deliberately uses a queue capacity of twice the event
count: it asserts the no-loss guarantee without conflating it with capacity
drops (which are tested separately, single-threaded).

## Reusable test utilities for the merged branches

All in `com.redstat.plugin.testutil`, with no dependency on A/B/C packages, so
they compile both before and after merge:

- **`SavingPluginFake.plugin(YamlConfiguration, Path, AtomicInteger)`** — a JDK
  proxy `Plugin` whose `saveConfig()` really writes `<dataFolder>/config.yml`.
  The foundation's `PluginFakes.plugin(...)` only counts saves; use that one
  for ordinary unit tests and this one for config round-trips. Agent C can use
  it for end-to-end `/redstat setkey` tests after merge.
- **`HttpTransportFake`** — a shape-only interface stub for Agent B's ingest
  transport: `Response send(String method, String url, Map<String,String>
  headers, String body)` with `Response(int status, String body)` and
  `isSuccess()`. It documents the expected signature, the exact `X-API-Key`
  header and a sample `/v1/ingest/events` call. Agent B should implement this
  interface (or an adapter with the same signature) in its own test suite and
  add a recording fake that queues responses for 429/5xx retry tests. It is
  intentionally in `testutil`, so it cannot collide with `com.redstat.plugin.ingest`.
- **`EventFactories.joinEvent(UUID[, String domain])` / `quitEvent(UUID)`** —
  contract-shaped `RedstatEvent`s using `TimeUtil.newId()` and
  `TimeUtil.nowIso()`, with a fresh session id and no privacy fields. Agent A
  can use them for listener/queue tests and Agent B for batches whose ids
  survive retries and disk re-reads.

## Deferred to the owning agents' suites

- **Agent A (capture):** listener behaviour for join/quit events, domain
  normalization/validation, event-thread no-I/O guarantees, session-id
  semantics and the wiring from listeners into `EventQueue`. This branch only
  tests the shared queue itself.
- **Agent B (HTTP/ingest):** actual transport calls, retry/backoff and 429/5xx
  handling, API-key header exactness on the wire, dedupe across retries, batch
  size cap and disk-buffer cap/oldest-first dropping. The fake describes the
  seam but does not exercise the implementation.
- **Agent C (commands/heartbeat):** timer period and scheduling behaviour,
  command permissions/registration, `plugin.yml` entries for commands, the
  `/redstat setkey` flow and the final `/redstat status` rendering that will
  consume `CompatibilityReport.summary()`.
- **Agent E (matrix):** real-server runs. Every matrix row remains `untested`;
  `CompatibilityReport.supported` must not be read as a passing integration
  result.

## Compatibility caveats

- **26.x server jars need a Java 25 JVM to start**, but the plugin is Java 21
  bytecode and Java 21 bytecode loads on Java 25. `CompatibilityReport`
  therefore reports a 26.x version string as `supported` even when the running
  JVM is Java 21. This is a language-level/version compatibility statement
  only; Agent E still has to verify it on a real server.
- The allowlist mirrors only the released rows of the matrix. `1.21.2` is
  absent (PaperMC never published it) and pre-release/RC strings are excluded
  because the matrix says they must not back production support claims.
- `ConfigManager.getMaskedApiKey()` masks by showing the first four characters.
  A key shorter than four characters is therefore effectively visible in full;
  the tests use realistic key lengths. Changing that helper is outside this
  branch's scope.
- `WarningLogger` has no access to configuration, so its "no key leakage"
  guarantee depends on callers never passing the key as a reason or message —
  documented in the foundation handoff and covered by a test.
- `EventQueue.offer` checks capacity and then inserts in two steps; under
  extreme concurrency a few events may be admitted past the nominal capacity.
  The no-loss test avoids capacity pressure, and capacity drops are asserted
  single-threaded. `HeartbeatQueue` has no dropped counter, so status output
  must not imply heartbeat drops are tracked.
- A benign Gradle warning appears about the auto-detected Java 25 installation
  at `/opt/java/jdk-25.0.4.1`; the toolchain is pinned to Java 21 and the build
  is unaffected.
