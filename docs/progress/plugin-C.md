# Plugin C — heartbeat + commands — progress

Branch: `plugin-c-commands`. No merges performed.

## What was built

- **`tasks/HeartbeatTask.java`** — implements `Runnable`. Its entire job is to
  read the online player count and enqueue exactly one `HeartbeatSample` from
  `HeartbeatQueue.instance()`. No network, no world mutation, no blocking work.
  A rejected offer emits a warning through the shared `WarningLogger` keyed by a
  fixed reason (`heartbeat-queue-full`), so repeated rejections are rate-limited.
  The count is read via `Bukkit.getServer().getOnlinePlayers().size()` with a
  null-server guard (a missing server in unit tests becomes `0`). The default
  constructor is production-ready; a package-private constructor injects an
  `IntSupplier`, a `HeartbeatQueue` and a `WarningLogger` for deterministic tests.
- **`commands/RedstatCommand.java`** — implements `CommandExecutor`:
  - `setkey <key>` (`redstat.admin`) writes `api.key` through `ConfigManager.set`
    + `save`, then confirms with the masked prefix only. Keys of four characters
    or fewer are hidden entirely (`<set>`), since a four-character "masked
    prefix" would otherwise be the whole secret.
  - `status` (`redstat.use`, with `redstat.admin` accepted too) prints the masked
    key, scheduler type via `scheduler.isFolia()`, `EventQueue`/`HeartbeatQueue`
    sizes, dropped count, and the config values. No full key is ever printed.
  - `reload` (`redstat.admin`) calls `plugin.reloadConfig()` then
    `ConfigManager.load()` and reports success.
  - `help`, empty args and unknown subcommands print concise usage. No stack
    traces leak to the sender.
- **`plugin.yml`** — additive `commands.redstat` (description, usage, `rs` alias)
  and `permissions` sections. `redstat.admin` defaults to `op` and has
  `redstat.use` as a child (admin implies use); `redstat.use` defaults to `true`.
  All foundation fields are unchanged.
- **`RedstatPlugin.java`** — additive wiring at the `// AGENT C` comments:
  registers `getCommand("redstat").setExecutor(new RedstatCommand(config, scheduler, this))`
  and schedules `new HeartbeatTask(warnings)` with
  `scheduler.runTimerAsync(task, ticks, ticks)` where
  `ticks = max(1, heartbeat.interval-seconds * 20)`. No Bukkit scheduler call is
  made directly. The `AGENT C` note in `onDisable()` records that the scheduler
  abstraction exposes no cancellation handle (the timers stop with the
  plugin/server), so there is nothing to cancel explicitly.
- **Tests** (4 new classes): `HeartbeatTaskTest`, `RedstatCommandTest`,
  `PluginYmlTest`, plus `CommandFakes` (JDK dynamic-proxy fakes for
  `CommandSender` and `Plugin`, mirroring the foundation's `PluginFakes` style).
  No Mockito, no server, no network.

## Decisions / deviations

- The brief wrote `new HeartbeatSample(TimeUtil.nowIso(), count)`, but the
  foundation's actual record constructor is `HeartbeatSample(int onlineCount,
  String occurredAt)` (confirmed in `docs/progress/plugin-foundation.md`). The
  code uses the real signature: `new HeartbeatSample(count, TimeUtil.nowIso())`.
- The brief wrote `Bukkit.getOnlinePlayers().size()` with a null-server guard;
  the implementation goes through `Bukkit.getServer()` first, which is the same
  collection but lets us guard the null case cleanly.
- `reload` needs a real disk reload; `ConfigManager` has no `reload()` method, so
  the command uses `Plugin.reloadConfig()` (already on the injected `Plugin`)
  followed by `ConfigManager.load()` to re-fill defaults and re-tighten config
  permissions. No files outside my ownership were changed.
- Source-level scheduler hygiene is asserted by a test that reads both
  `HeartbeatTask.java` and `RedstatPlugin.java` and fails on `org.bukkit.scheduler`,
  `getScheduler()` or `runTaskTimer`. All timer scheduling goes through
  `Scheduler.runTimerAsync`, so on Folia the task runs on the global region
  scheduler.

## Verification

- `./gradlew build --offline` — **BUILD SUCCESSFUL**, 32 tests passed (13 from
  the foundation, 19 new/command/heartbeat/plugin.yml checks).
- `plugin.yml` was parsed with Bukkit's `YamlConfiguration` in a unit test, so
  YAML validity and both additive sections are verified, not just substring
  matched.

## Handoff

- New production API used elsewhere: `com.redstat.plugin.tasks.HeartbeatTask`
  (constructor `HeartbeatTask(WarningLogger)`), and
  `com.redstat.plugin.commands.RedstatCommand(ConfigManager, Scheduler, Plugin)`.
- Agent B's batch timer is still free to register at its own `// AGENT B` comment;
  the heartbeat timer is independent and uses the same `Scheduler` abstraction.
- No other agent's package was edited. No merge performed.
