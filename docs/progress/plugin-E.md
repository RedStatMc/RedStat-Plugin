# Progress — Plugin E (integration matrix)

Date: 2026-11-23 (initial runs) / 2026-11-24 (Folia fix re-verification)
Branch: `plugin-e-matrix`. No merge of this branch into master. No main source
changed by this agent; master fix `66f926a` was fast-forward-merged into the
worktree for the re-verification.

## Scope of work

Real-server integration testing, recorded honestly. Only the four build rows
actually run were promoted from `untested`; every other row in
`docs/SUPPORT_MATRIX.md` stays `untested`. The original runs used a jar built
locally with `./gradlew build --offline`
(`build/libs/redstat-1.0.0-all.jar`, 381,011 bytes). The 2026-11-24 Folia
re-verification used a freshly rebuilt jar after fast-forwarding master fix
`66f926a`: same path, 381,274 bytes,
SHA-256 `a821e13479983ed7d91471e4f004d226ad4f76d1e67e6cfe781b9a8bf6dc13ac`.

No databases, proxies or containers were started. Paper/Folia jars were fetched
from the content-addressed URLs pinned in `docs/SUPPORT_MATRIX.md` with a
descriptive User-Agent and verified with `sha256sum -c` before use. All server
installs lived under `/tmp/opencode/plugin-e-matrix/<build>/` and were never
committed (one folder per build; separate `logs/` per run).

## Jars and runtimes (exact pins)

| Build | Build id / channel | SHA-256 (matched Fill API) | Java used |
| --- | --- | --- | --- |
| Paper 1.21.4 | 232 / STABLE | `5ee4f542f628a14c644410b08c94ea42e772ef4d29fe92973636b6813d4eaffc` | `/opt/java/jdk-21.0.12/bin/java` (21.0.12) |
| Folia 1.21.8 | 6 / STABLE | `233843cfd5001b6f658fcab549178d694cc37f0277d004ea295de0a94c57278f` | `/opt/java/jdk-21.0.12/bin/java` (21.0.12) |
| Paper 1.21.11 | 132 / STABLE | `5ffef465eeeb5f2a3c23a24419d97c51afd7dbb4923ff42df9a3f58bba1ccfba` | `/opt/java/jdk-21.0.12/bin/java` (21.0.12) |
| Paper 26.3 | 259 / STABLE | `5efbc6ce4b8e128bfa77fa0d3e79132dfeaaab827abe0f87dd930535e5e489fd` | `/usr/lib/jvm/java-25-openjdk-arm64/bin/java` (25.0.4.1, arm64) |

Note: `/opt/java/jdk-25.0.4.1` exists but is x86-64 and cannot execute on this
arm64 host; the working Java 25 runtime is the arm64 OpenJDK path above. Because
Java 25 **was** available, the 26.x rows are not exempted for lack of a runtime.

## Method per build

1. `eula=true`; `online-mode=false`, small view distance; plugin jar in `plugins/`.
2. `plugins/Redstat/config.yml` pre-seeded with mode `0600`:
   `api.key: rsk_test`, and the then-configurable API URL
   `api.base-url: http://127.0.0.1:9` (connection refused, so the sender
   exercises the buffering path without a live API), flush 2 s, heartbeat 5 s,
   2 retry attempts / 100 ms base delay. The URL key has since been removed;
   the endpoint is fixed at `https://api.redstats.pro`.
3. A bounded Python driver started `java -Xms128M -Xmx512M -jar server.jar nogui`,
   waited for `Done (`, sent `redstat status` from the console, sent `stop`, and
   recorded exit codes and log files. **Two complete boots** (stop + restart)
   were run for every build.
4. Assertions: plugin enabled with no Redstat `SEVERE`/exception stack trace;
   `/redstat status` responds; status shows only `rsk_********` and never the
   full key; clean `Disabling Redstat v1.0.0` and process exit code 0. A repo-wide
   grep over every captured log found **zero** occurrences of `rsk_test`.
5. Join/quit: a throwaway fixture plugin (compiled against Paper API 1.21.4,
   not committed) fired a synthetic `PlayerHandshakeEvent` with vhost
   `Vote-Site.Example.COM:25565.`, then `PlayerJoinEvent` and `PlayerQuitEvent`
   with a JDK-proxy `Player` (UUID `11111111-2222-3333-4444-555555555555`).
   Paper requires the handshake event off the primary thread, so the fixture
   fires it on the async scheduler and the join/quit on the primary scheduler.
   For these runs the flush interval was raised to 30 s so `/redstat status`
   showed the two queued events, then `onDisable()` flushed them to
   `plugins/Redstat/buffer/events.jsonl` for inspection.

Raw evidence (not committed):
`/tmp/opencode/plugin-e-matrix/<build>/logs/<label>.log` and the matching
`<label>.json` assertion snapshot. Labels: `boot1`, `boot2`, `fixture`
(`fixture2`/`fixture3` for the first Paper 1.21.4 attempts).

## Results

### E1 — Paper 1.21.4 build 232 — PASSING

Load: pass. Restart: pass. Join/quit: pass (synthetic, with vhost).

Evidence — `/tmp/opencode/plugin-e-matrix/paper-1.21.4/logs/boot1.log`:

```
161: [20:20:46 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Bukkit).
165: [20:20:50 INFO]: Done (290.919s)! For help, type "help"
171: [20:20:51 INFO]: Redstat status:
172: [20:20:51 INFO]:   API key: rsk_********
173: [20:20:51 INFO]:   Scheduler: Bukkit
180: [20:20:51 INFO]: [Redstat] Disabling Redstat v1.0.0
```

Evidence — `boot2.log` (restart, heartbeat timer demonstrably running):

```
70: [20:23:47 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Bukkit).
74: [20:23:52 INFO]: Done (145.614s)! For help, type "help"
77: [20:24:00 INFO]:   API key: rsk_********
79: [20:24:01 INFO]:   Queues: events=0, heartbeats=1, dropped=0
83: [20:24:02 WARN]: [Redstat] [Redstat] Ingest request failed (ConnectException) after 2 attempt(s); events will be buffered locally
87: [20:24:05 INFO]: [Redstat] Disabling Redstat v1.0.0
```

The `Ingest request failed` warning is the expected consequence of the
deliberately unreachable base URL; it is a rate-limited warning, not a stack
trace. No Redstat `SEVERE`, no Redstat stack frames, exit code 0 on both boots.

Join/quit evidence — `fixture3.log` and
`paper-1.21.4/plugins/Redstat/buffer/events.jsonl`:

```
110: [21:02:09 INFO]: [RedstatFixture] FIXTURE fired handshake for ... vhost=Vote-Site.Example.COM:25565.
146: [21:02:22 INFO]: [RedstatFixture] FIXTURE fired join + quit for ...
149: [21:02:22 INFO]:   Queues: events=2, heartbeats=0, dropped=0
```

```json
{"type":"join","event_id":"7bc3749a-2aab-43b1-abe0-0f8a5eb25d6e","player_uuid":"11111111-2222-3333-4444-555555555555","session_id":"63db8375-f075-4c11-840f-b8e00cd58bf2","occurred_at":"2026-11-23T21:02:22.299531872Z","domain":"vote-site.example.com","metadata":{}}
{"type":"quit","event_id":"ad970b8b-545f-4665-912b-1d6578eee616","player_uuid":"11111111-2222-3333-4444-555555555555","session_id":"63db8375-f075-4c11-840f-b8e00cd58bf2","occurred_at":"2026-11-23T21:02:22.324672705Z","metadata":{}}
```

The vhost was normalized to `vote-site.example.com`, both events share one
session id, and no IP/chat/inventory fields are present.

### E2 — Folia 1.21.8 build 6 — initially FAILED, re-verified PASSING

**Final status: PASSING** with the jar rebuilt after master fix `66f926a`
(2026-11-24). The evidence below is kept in chronological order: first the
original failure with the pre-fix jar, then the successful re-verification that
supersedes it in the support matrix.

Evidence — `/tmp/opencode/plugin-e-matrix/folia-1.21.8/logs/boot1.log`:

```
54: [20:29:19 ERROR]: [Redstat] Folia detected but its scheduler could not be resolved via reflection. Telemetry tasks are disabled; the Bukkit scheduler will not be used.
56: 	at redstat-1.0.0-all.jar/com.redstat.plugin.scheduler.FoliaScheduler.<init>(FoliaScheduler.java:56)
57: 	at redstat-1.0.0-all.jar/com.redstat.plugin.scheduler.SchedulerFactory.detect(SchedulerFactory.java:25)
58: 	at redstat-1.0.0-all.jar/com.redstat.plugin.RedstatPlugin.onEnable(RedstatPlugin.java:42)
71: Caused by: java.lang.NoSuchMethodException: io.papermc.paper.threadedregions.scheduler.FoliaGlobalRegionScheduler.runAtFixedRate(org.bukkit.plugin.Plugin,java.util.function.Consumer,long,long,java.util.concurrent.TimeUnit)
77: [20:29:19 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Folia).
81: [20:29:24 INFO]: Done (191.219s)! For help, type "help"
281: [20:30:15 INFO]:   Queues: events=0, heartbeats=0, dropped=0
```

`boot2.log` reproduces the same ERROR, stack frames and `NoSuchMethodException`
(lines 46–67), with `heartbeats=0` at line 83. `/redstat status` works, the
masked key is shown, and shutdown is clean (exit 0), but the ERROR plus Redstat
stack trace and the disabled telemetry timers fail the stated assertions. That
initial run was therefore recorded as `failed`.

#### E2 re-verification with fix `66f926a` (2026-11-24) — PASSING

The worktree was fast-forwarded from `6ccd0cc` to master `66f926a` and
`./gradlew build --offline` rebuilt the jar (SHA-256 `a821e134…dc13ac`). The
same pinned Folia 1.21.8 b6 jar was reused. Config used a **normal**
`buffer.max-size-mb: 8` (no inflated workaround), flush 2 s, heartbeat 5 s,
`api.key: rsk_test`, and the then-configurable
`api.base-url: http://127.0.0.1:9` (removed since; the endpoint is fixed at
`https://api.redstats.pro`). The throwaway fixture
was made Folia-compatible (`folia-supported: true`; handshake on a plain thread,
join/quit dispatched via the global region scheduler).

A first attempt (`fixed-boot1`) is **excluded from the pass evidence**: the
fixture jar initially lacked `folia-supported: true` and failed to load
(`Could not load plugin 'RedstatFixture v1.0' as it is not marked as supporting
Folia!`), and the console command was rejected; the Redstat plugin itself did
enable cleanly with no ERROR. The fixture was corrected and the load/restart
pair below was run with the final fixture and config.

Load (`folia-1.21.8/logs/fixed-boot2.log`), with diagnostic fixture ticks
proving the global region fixed-rate scheduler actually fires:

```
54: [04:34:22 INFO]: [RedstatFixture] FIXTURE scheduler method: public io.papermc.paper.threadedregions.scheduler.ScheduledTask io.papermc.paper.threadedregions.scheduler.FoliaGlobalRegionScheduler.runAtFixedRate(org.bukkit.plugin.Plugin,java.util.function.Consumer,long,long)
55: [04:34:22 INFO]: [RedstatFixture] FIXTURE scheduled diagnostic fixed-rate task
57: [04:34:22 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Folia).
85: [04:34:36 INFO]: [RedstatFixture] FIXTURE fired handshake for 11111111-2222-3333-4444-555555555555 vhost=Vote-Site.Example.COM:25565.
86: [04:34:38 INFO]: [RedstatFixture] FIXTURE fired join + quit for 11111111-2222-3333-4444-555555555555
99: [04:34:50 INFO]: Redstat status:
100: [04:34:50 INFO]:   API key: rsk_********
101: [04:34:50 INFO]:   Scheduler: Folia (global region)
102: [04:34:51 INFO]:   Queues: events=0, heartbeats=2, dropped=0
104: [04:34:51 INFO]:   Config: buffer-max=8MB
116: [04:34:55 INFO]: [Redstat] Disabling Redstat v1.0.0
```

Restart (`fixed-boot3.log`):

```
51: [04:37:05 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Folia).
62: [04:37:19 INFO]: [RedstatFixture] FIXTURE fired handshake for ... vhost=Vote-Site.Example.COM:25565.
63: [04:37:19 INFO]: [RedstatFixture] FIXTURE fired join + quit for ...
79: [04:37:33 INFO]:   API key: rsk_********
81: [04:37:33 INFO]:   Queues: events=0, heartbeats=2, dropped=0
83: [04:37:33 INFO]:   Config: buffer-max=8MB
94: [04:37:37 INFO]: [Redstat] Disabling Redstat v1.0.0
```

Both boots: no `[ERROR]` line from Redstat, no `com.redstat.plugin` stack
frames, masked key only, exit code 0. Expected `Ingest request failed
(ConnectException) … events will be buffered locally` warnings still appear
because the API is deliberately unreachable. Grep of all re-verification logs
found zero occurrences of the full key `rsk_test`.

Join/quit + MB fix evidence — `folia-1.21.8/plugins/Redstat/buffer/events.jsonl`
after the restart contains 4 lines (two original, two from the restart), all
with the normalized vhost and shared session ids, and no
`Disk buffer at its size cap` warning anywhere in either log:

```json
{"type":"join","event_id":"4e9b656a-8115-46f8-9b61-6c0facb9e9d4","player_uuid":"11111111-2222-3333-4444-555555555555","session_id":"8eac7e1b-4a3f-4b5a-8b2a-0143916b250d","occurred_at":"2026-11-24T04:34:38.859385214Z","domain":"vote-site.example.com","metadata":{}}
{"type":"quit","event_id":"c2a3091a-b76e-45b3-9540-67996528560a","player_uuid":"11111111-2222-3333-4444-555555555555","session_id":"8eac7e1b-4a3f-4b5a-8b2a-0143916b250d","occurred_at":"2026-11-24T04:34:38.897010891Z","metadata":{}}
```

The `domain=vote-site.example.com`, one shared session id per join/quit pair,
and the absence of size-cap drops with `max-size-mb: 8` confirm both fixes at
runtime.

### E3 — Paper 1.21.11 build 132 — PASSING

Load: pass. Restart: pass. Join/quit: pass (synthetic, with vhost).

Evidence — `paper-1.21.11/logs/boot1.log` / `boot2.log`:

```
56: [20:38:03 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Bukkit).
59: [20:38:10 INFO]: Done (234.016s)! For help, type "help"
74: [20:38:19 INFO]:   API key: rsk_********
76: [20:38:19 INFO]:   Queues: events=0, heartbeats=1, dropped=0
82: [20:38:23 INFO]: [Redstat] Disabling Redstat v1.0.0
```

```
45: [20:40:30 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Bukkit).
48: [20:40:36 INFO]: Done (112.778s)! For help, type "help"
58: [20:40:45 INFO]:   API key: rsk_********
60: [20:40:45 INFO]:   Queues: events=0, heartbeats=1, dropped=0
66: [20:40:49 INFO]: [Redstat] Disabling Redstat v1.0.0
```

No Redstat `SEVERE`/stack frames; exit 0 on both boots. Fixture evidence
(`fixture.log` lines 60–61, `events.jsonl`) shows the same join/quit pair with
`domain=vote-site.example.com` and one shared session id.

### E4 — Paper 26.3 build 259 — PASSING (Java 25 runtime)

Load: pass. Restart: pass. Join/quit: pass (synthetic, with vhost). This is the
first real verification that the Java 21 shaded jar runs on a Java 25 server;
no API-level incompatibility was observed.

Evidence — `paper-26.3/logs/boot1.log` / `boot2.log`:

```
51: [20:44:37 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Bukkit).
57: [20:44:45 INFO]: Done (156.447s)! For help, type "help"
63: [20:44:53 INFO]: Redstat status:
64: [20:44:53 INFO]:   API key: rsk_********
66: [20:44:53 INFO]:   Queues: events=0, heartbeats=1, dropped=0
70: [20:44:54 WARN]: [Redstat] [Redstat] Ingest request failed (ConnectException) after 2 attempt(s); events will be buffered locally
74: [20:44:57 INFO]: [Redstat] Disabling Redstat v1.0.0
```

```
44: [20:47:08 INFO]: [Redstat] Redstat 1.0.0 enabled (scheduler=Bukkit).
50: [20:47:15 INFO]: Done (121.427s)! For help, type "help"
54: [20:47:24 INFO]:   API key: rsk_********
60: [20:47:28 WARN]: [Redstat] [Redstat] Ingest request failed (ConnectException) after 2 attempt(s); events will be buffered locally
64: [20:47:28 INFO]: [Redstat] Disabling Redstat v1.0.0
```

No Redstat `SEVERE`/stack frames; exit 0 on both boots. Fixture evidence
(`fixture.log` lines 54–55, `events.jsonl`) shows the join/quit pair with
`domain=vote-site.example.com`.

## Findings (status after 2026-11-24)

1. **Folia scheduler reflection — FIXED and re-verified.** The original E2 runs
   failed because the plugin looked up
   `FoliaGlobalRegionScheduler.runAtFixedRate(Plugin, Consumer, long, long,
   TimeUnit)`, absent at runtime. Master commit `66f926a` resolves the
   tick-based `runAtFixedRate(Plugin, Consumer, long, long)` signature with a
   legacy TimeUnit fallback. Re-running Folia 1.21.8 b6 with the rebuilt jar
   removed the ERROR/stack trace and produced `heartbeats=2` on both boots.
   No main source was changed by this agent.
2. **`buffer.max-size-mb` unit bug — FIXED and re-verified.** Previously
   `DiskBuffer(long maxSizeMb, WarningLogger)` forwarded the raw value as bytes,
   so `max-size-mb: 1` meant a 1-byte cap (hence
   `Disk buffer at its size cap; dropped 2 oldest event(s)` and an empty
   `events.jsonl` in the original Paper 1.21.4 fixture run, which needed an
   inflated `max-size-mb: 1000000` workaround). Commit `66f926a` converts
   MB → bytes; the Folia re-verification used a normal `max-size-mb: 8` and
   retained all buffered join/quit events with no size-cap warning.
3. **Fixture/watchdog noise, not a plugin failure.** During the successful
   Paper 1.21.4 `fixture3` run, Paper's watchdog printed a thread dump because
   creating the JDK-proxy `Player` took ~10 s on this slow VM (log lines
   111–144, frames inside `redstat-fixture.jar`). The events still fired and
   were captured; no `com.redstat.plugin` frames appear in that dump.
4. **Slow first boot on Paper 1.21.4.** `boot1.log` reached `Done (290.919s)`
   after the driver's 240 s poll window, so the driver recorded
   `done: false`; the queued status/stop commands still executed correctly and
   exit code was 0. `boot2` started within the window. This is VM slowness, not
   a plugin assertion.

## Untested and why

- **19 of 23 released build rows** are untested: the remaining Paper builds and
  the other 7 Folia builds were not run (Agent E time-boxed to one build per
  major line plus the Folia case, which was initially failing and is now fixed
  and re-verified). No Java-runtime obstacle applies to the remaining 26.x
  rows: Java 25 was available but only Paper 26.3 was run.
- **All 12 pre-release/RC rows** are untested, as the matrix already states.
- **Paper forks** (Purpur, Pufferfish, …): no PaperMC API build numbers, none
  downloaded or run.
- **Real player connections / proxy UUID rewriting**: the fixture uses synthetic
  Bukkit events, not a real Minecraft client or Velocity/BungeeCord. No claim is
  made about handshake UUID parity behind a proxy.
- **Live API success path**: the API was deliberately unreachable, so only
  validation failure/buffering was exercised; no 2xx ingest or key-validation
  success was tested.

## Verification

- Original pass: `./gradlew build --offline` — BUILD SUCCESSFUL (no main source
  changes by Agent E; docs only).
- Re-verification: `git merge --ff-only master` moved `plugin-e-matrix` from
  `6ccd0cc` to `66f926a`, then `./gradlew build --offline` — BUILD SUCCESSFUL,
  producing the fixed jar `a821e134…dc13ac` used for the Folia re-run.
- `SupportMatrixTest` still holds: the version rows, Folia column and Java 25
  note are unchanged in structure.
- Commits on `plugin-e-matrix`: `docs: integration matrix results` followed by
  `docs: re-verify Folia after scheduler fix`. **Not merged into master.**
