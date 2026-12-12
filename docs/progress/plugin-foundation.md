# Plugin foundation — progress

Branch: `plugin-foundation`. No merges performed.

## What was built

- **Gradle Kotlin DSL project**: `settings.gradle.kts` (`rootProject.name = "redstat"`),
  `build.gradle.kts` (Java 21 toolchain, UTF-8, Paper API 1.21.4 as `compileOnly`
  from `repo.papermc.io`, Gson 2.11.0, JUnit Jupiter 5.10.2, Shadow 8.x).
  `version` comes from `gradle.properties` (`1.0.0`); `group` is `com.redstat`.
  `shadowJar` produces `build/libs/redstat-1.0.0-all.jar` with classifier `all`
  and relocates `com.google.gson` to `com.redstat.plugin.shaded.gson`. `check`
  explicitly depends on `test`; `build` also produces the shaded jar.
  The Shadow plugin is applied as `com.gradleup.shadow` **8.3.6** — the
  maintained 8.x line, with the same `com.github.jengelman.gradle.plugins.shadow`
  implementation packages. The 8.1.1 marker bundles ASM 9.4, which fails on
  Java 21 class files (`Unsupported class file major version 65`); 8.3.6 bundles
  ASM 9.7.1 and works. Verified via `./gradlew clean build`: **BUILD SUCCESSFUL**,
  13 tests passed.
- **Gradle wrapper** pinned to 8.10.2: `gradlew`, `gradlew.bat`,
  `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar`.
  The scripts and jar were fetched from the official Gradle v8.10.2 GitHub tag
  because no `gradle` CLI is installed. `./gradlew --version` was verified and
  successfully bootstrapped Gradle 8.10.2.
- **`plugin.yml`**: name `Redstat`, main `com.redstat.plugin.RedstatPlugin`,
  version filtered from Gradle via `processResources { filesMatching("plugin.yml") { expand(...) } }`,
  `api-version: '1.21'`, `folia-supported: true`, description, author
  `RedStatMc`, website. No commands/permissions yet (Agent C adds them additively).
- **Lifecycle**: `RedstatPlugin` loads config, detects the scheduler, builds a
  rate-limited warning logger, logs a short key-free startup line, and exposes
  shared services. `onDisable()` is a clean no-op hook. Additive `// AGENT A/B/C/D`
  wiring comments are in place.
- **Config**: `ConfigManager` with all ten specified defaults, typed getters and
  named convenience getters, `set`/`save` for `/redstat setkey`, a masked-key
  helper, and best-effort POSIX `rw-------` permissions via
  `Files.setPosixFilePermissions` (never fails enable on Windows).
- **Logging**: `WarningLogger` keyed by reason with a configurable window and
  injectable clock for deterministic tests; prefix `[Redstat]`; `reset()`.
- **Scheduling**: `Scheduler` interface, `BukkitScheduler` (Bukkit timers),
  `FoliaScheduler` (pure reflection against `getGlobalRegionScheduler()` /
  `execute` / `runAtFixedRate`, ticks converted at 50 ms/tick, no Bukkit
  scheduler calls), and `SchedulerFactory` with cached one-time detection and
  a no-op Folia fallback that never touches the Bukkit scheduler.
- **Models/util**: `TimeUtil` (ISO-8601 UTC, UUID ids), immutable
  `RedstatEvent`, `HeartbeatSample` and `EventBatch` records with exact
  snake_case JSON names and no IP field of any kind.
- **Tests**: 5 JUnit 5 test classes (config, warnings, time/IDs, JSON models,
  scheduler detection) using a small JDK dynamic-proxy `Plugin` fake
  (`testutil.PluginFakes`) rather than Mockito: Mockito 5's inline mock maker
  attaches a Byte Buddy agent, which is unavailable/noisy in this sandbox.
  `README.md`, `CHANGELOG.md` and this progress report.

## Assumptions / decisions

- **Reflective Folia approach**: there is intentionally no compile-time Folia
  dependency. Detection uses `Class.forName("io.papermc.paper.threadedregions.RegionizedServer")`.
  If detection succeeds but reflection fails, we log SEVERE and return a no-op
  scheduler with `isFolia() == true` rather than falling back to the Bukkit
  scheduler, which is unsupported on Folia.
- Folia's `runAtFixedRate` takes a `TimeUnit`, while our contract is in ticks;
  the adapter converts with `ticks * 50 ms`.
- Gson omits null fields by default, so a null `domain` is omitted from JSON
  (which the contract allows); `metadata` defaults to an empty map.
- `ConfigManager` accepts `org.bukkit.plugin.Plugin` (not `JavaPlugin`) so it is
  testable with a JDK proxy; `RedstatPlugin` passes itself at enable time.
- Paper API 1.21.4 exposes `io.papermc.paper.threadedregions.scheduler.*` stubs;
  our Folia marker is `RegionizedServer`, which is Folia-only and absent from
  Paper API, so detection is reliable.
- The API base-url default was the literal `https://api.example.com` from the
  brief; operators had to set the real URL and key before ingest worked. This
  historical setting was later removed: the endpoint is now fixed at
  `https://api.redstats.pro` and obsolete config keys are migrated on load.
- The website value in `plugin.yml` is `https://redstatmc.com` (placeholder to
  confirm with the orchestrator).

## Handoff — exact API for later agents

All classes are in `com.redstat.plugin` unless noted.

- `RedstatPlugin`: `config()`, `warnings()`, `scheduler()`; lifecycle in
  `onEnable()`/`onDisable()` with additive `AGENT A/B/C/D` comments.
- `config.ConfigManager(org.bukkit.plugin.Plugin)`: `load()`, `save()`, `set(String, Object)`,
  `getString/getInt/getBoolean/getLong(String)`, `configFile()`,
  `tightenPermissions(Path)`, `getApiKey()` (the historical `getBaseUrl()`
  getter was removed when the endpoint became fixed),
  `getMaskedApiKey()`, `getBatchSize()`, `getFlushIntervalSeconds()`,
  `getMaxAttempts()`, `getBaseDelayMs()`, `getMaxSizeMb()`,
  `getWarningRateLimitSeconds()`, `getHeartbeatIntervalSeconds()`, `isDebug()`.
- `logging.WarningLogger`: `warn(String reason, String message)`,
  `warn(String reason)`, `reset()`. **Never pass the API key as reason/message.**
- `scheduler.Scheduler`: `runAsync(Runnable)`,
  `runTimerAsync(Runnable, long delayTicks, long periodTicks)`, `isFolia()`.
  `scheduler.SchedulerFactory.detect(Plugin)`, `isFolia()`, `resetForTests()`.
  Implementations: `BukkitScheduler(Plugin)`, `FoliaScheduler(Plugin)`.
- `util.TimeUtil`: `nowIso()`, `toIso(Instant)`, `newId()`.
- `model.RedstatEvent`: canonical constructor
  `(String type, String eventId, String playerUuid, String sessionId,
  String occurredAt, String domain, Map<String,Object> metadata)` plus a 6-arg
  overload without metadata; `toJson()`. Accessors are record accessors
  (`type()`, `eventId()`, `playerUuid()`, `sessionId()`, `occurredAt()`,
  `domain()`, `metadata()`).
- `model.HeartbeatSample(int onlineCount, String occurredAt)`, `toJson()`.
- `model.EventBatch(List<RedstatEvent> events)`, `toJson()`, and static
  `EventBatch.toJson(List<RedstatEvent>)`.

Contract fields for ingest: event JSON `type`, `event_id`, `player_uuid`,
`session_id`, `occurred_at`, `domain?`, `metadata?`; batch `{"events": [...]}`;
heartbeat `{"online_count": n, "occurred_at": ...}`; key header `X-API-Key`.
No `ip` field anywhere.
