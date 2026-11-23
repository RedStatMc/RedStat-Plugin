# Redstat Plugin — Phase 1 plan

Separate repo at `redstats/plugin`. Target: Paper, Folia and Paper forks,
Minecraft 1.21 through the latest 26.x. Java 21 only. No Velocity/BungeeCord.

## Packages (`com.redstat.plugin`)

```
RedstatPlugin.java          # lifecycle, wires everything
config/                     # config.yml load/save, key storage (tight perms)
scheduler/                  # Scheduler abstraction + Folia/Bukkit detection
ingest/                     # HTTP client, batching, retry/backoff, disk buffer
capture/                    # listeners, domain normalization, thread-safe queue
commands/                   # /redstat commands + permissions
util/                       # rate-limited warnings, event ids, clock
```

`Scheduler` exposes `runAsync(Runnable)`, `runTimerAsync(Runnable, delay, period)`
and `runEntityAsync(...)`; `FoliaScheduler` uses reflection against Folia's
region/global schedulers so the jar has no hard Folia dependency, and
`BukkitScheduler` uses the Bukkit scheduler. Detection is a one-time class check
at enable time. Event handlers only validate, normalize and enqueue — no I/O.

## Data contract

From `../web/docs/openapi.yaml`: `X-API-Key` header; `POST /v1/ingest/events`
with `{"events":[{type,event_id,player_uuid,session_id,occurred_at,domain?,metadata?}]}`;
`POST /v1/ingest/heartbeat` with `{"online_count":n,"occurred_at":...}`;
`GET /v1/ingest/validate` for startup key validation. No IP/chat/inventory data.

## Subagent split (branches, sequential merges)

0. `plugin-foundation` — Gradle Kotlin DSL, Java 21, shaded jar with relocated
   deps, plugin.yml (`folia-supported: true`), config, logging, scheduler
   abstraction and detection.
1. Parallel: `plugin-a-capture` (listeners + queue + domain), `plugin-b-http`
   (client, batching, retries, dedupe, disk buffer), `plugin-c-commands`
   (heartbeat task + commands/permissions), `plugin-d-tests` (unit tests +
   compatibility layer tests).
2. `plugin-e-matrix` — real-server integration matrix, results recorded in
   `docs/SUPPORT_MATRIX.md` (untested versions listed as untested).

Each agent tests, builds, writes `docs/progress/<agent>.md`, commits on its own
branch and does not merge. The orchestrator merges sequentially and resolves
conflicts by reading both sides.
