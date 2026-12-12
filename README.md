# Redstat — Minecraft plugin

Privacy-conscious server telemetry for RedStatMc. Captures event type, player
UUID, the player's current in-game name on join, session ID, timestamp and (on
join) the normalized handshake hostname. When `capture.ip` is enabled (the
default), a join also carries the player's IP for country attribution. Chat
content and inventory data are never collected.

Requires **Java 21** and a Paper-compatible 1.21+ server (Folia is supported via
reflective scheduler detection). This module targets Paper API 1.21.4 and uses
`api-version: '1.21'`.

## Install

1. Download `redstat-1.2.7-all.jar` from the release (or build it with
   `./gradlew build`; output is `build/libs/redstat-<version>-all.jar`).
   The API must be on the current web build first: older APIs reject the
   join-only `player_name` field.
2. Copy it into your server's `plugins/` directory.
3. Start the server once. `plugins/Redstat/config.yml` is generated with
   owner-only (`rw-------`) permissions where POSIX permissions are available.
4. Set your key **in-game or from the console** with `/redstat setkey <key>`.
   The key is written to `config.yml` and never printed in full in logs or
   `/redstat status` (a short masked prefix only).
5. Restart or reload as instructed by the command. The plugin validates the key
   against `GET /v1/ingest/validate` before ingesting.

The API key is sent in the `X-API-Key` header described by
`web/docs/openapi.yaml`. A bad key, an unreachable API or a full disk never
disables the plugin: failures degrade to disk buffering with rate-limited
warnings. Buffered events are retried automatically every 60 seconds (and by
`/redstat dump`); they keep their original `event_id`, so the API deduplicates
anything that is resent.

## Building

```sh
./gradlew build          # tests + shaded jar
./gradlew test           # unit tests only
```

The Gradle wrapper is pinned to Gradle 8.10.2 and needs no local Gradle install.
The first run downloads the Gradle distribution. Gson is shaded and relocated
to `com.redstat.plugin.shaded.gson` so it cannot clash with other plugins.

## Configuration reference

The API endpoint is fixed at `https://api.redstats.pro` and is not configurable.
Older config files that still contain `api.base-url` (or the older alias
`api.url`) are migrated automatically: the obsolete key is removed on load and
telemetry always goes to the official endpoint.

| Key | Default | Meaning |
| --- | --- | --- |
| `api.key` | `''` | API key sent as `X-API-Key`. Set with `/redstat setkey`. |
| `capture.ip` | `true` | Capture the player's join IP for country attribution; set `false` to opt out. |
| `ingest.batch-size` | `100` | Max events per POST (API cap is 1000). |
| `ingest.flush-interval-seconds` | `5` | How often queued events are flushed. |
| `retry.max-attempts` | `5` | Max attempts per batch, including the first. |
| `retry.base-delay-ms` | `500` | Base delay for exponential backoff. |
| `buffer.max-size-mb` | `8` | Hard cap for the on-disk buffer. |
| `warnings.rate-limit-seconds` | `60` | At most one warning per reason per window. |
| `heartbeat.interval-seconds` | `30` | Online-count heartbeat interval. |
| `performance.enabled` | `true` | Enable the performance telemetry subsystem. |
| `performance.interval-summary-seconds` | `15` | Tick summary sample and upload interval. |
| `performance.interval-jvm-seconds` | `15` | JVM/CPU/memory collection interval. |
| `performance.interval-gc-seconds` | `30` | GC counter/delta collection interval. |
| `performance.interval-world-seconds` | `60` | World/entity collection interval (advanced only). |
| `performance.interval-chunk-seconds` | `60` | Chunk/block-entity collection interval (advanced only). |
| `performance.advanced.enabled` | `false` | Master opt-in for per-world, entity and chunk collection. |
| `performance.entities.enabled` | `true` | Entity breakdown when advanced collection is on. |
| `performance.chunks.enabled` | `true` | Chunk/block-entity counts when advanced collection is on. |
| `debug` | `false` | Verbose diagnostics; never logs the API key or player IP. |

## Updating the plugin

`/redstat update` checks GitHub Releases for the official repository
(`RedStatMc/RedStat-Plugin`), compares the latest published stable tag with the
running plugin version, and installs a newer release when one exists. It is a
network operation and runs off the server tick thread.

On a newer release the command:

1. selects the compatible shaded asset (`redstat-<version>-all.jar`),
2. downloads it into `plugins/Redstat/update`,
3. verifies GitHub's SHA-256 asset digest when GitHub provides one,
4. validates the jar before touching the installed plugin: valid zip, matching
   `plugin.yml` name/main class/version, and the relocated Gson classes that
   make it a self-contained release,
5. backs up the current jar to `plugins/Redstat/backups`, stages the new jar
   beside the installed one and replaces it (atomically where the filesystem
   supports an atomic move).

**Permission:** `/redstat update` requires `redstat.update` or `redstat.admin`.
Both default to op, and `redstat.update` is a child of `redstat.admin`.

**Restart required:** a full server restart is needed to load the new jar.
`/reload` is not sufficient and can leave old classes loaded. The command says
so on success.

**Failure behavior:** GitHub/network errors, rate limits, a missing or
incompatible asset, checksum or jar-validation failures, and download/install
errors all leave the installed jar in place. If the jar cannot be replaced
because the file is locked (typically Windows while the server is running), the
replacement fails safely and the command prints the backup path. The latest
download is removed; only the backup is kept. To recover manually, stop the
server and copy the backup from `plugins/Redstat/backups/` over the installed
jar.

## Performance telemetry

Performance samples go to `POST /v1/ingest/performance` as
`{"samples":[...]}` through the same key-authenticated, retrying ingest
transport as events and heartbeats. The payload is snake_case and contains only
values the platform actually exposed. Paper reports server TPS, MSPT and a
600-sample local tick-time ring buffer (P50/P95/P99, min/max, >50/100/250 ms
spike counters). Folia reports **region TPS only** — a global TPS/MSPT is never
fabricated. JVM heap/non-heap/metaspace, separate process/system CPU, GC
deltas, online counts and availability metadata are included when available.

World, entity and chunk collection is opt-in (`performance.advanced.enabled`),
bounded and performed only on the Paper main thread through the scheduler's
region hook. It is skipped on Folia because cross-region reads from the global
region are unsafe; those fields are marked unavailable, not guessed. Samples
are held in a bounded in-memory queue; API failures produce rate-limited
warnings and leave the batch queued. A changed API key (including
`/redstat setkey`) is picked up by the next performance send. Use
`/redstat performance` for a safe status summary (never keys, IPs or player
names). Use `/redstat dump` to reload the disk buffer, collect every enabled
performance section once and send all queued events, heartbeats and samples
immediately; it runs off the tick thread and never prints keys or addresses.

## Privacy note

The IP sent on join is used only to attribute a country to the player. It is
never written to plugin logs, never added to event metadata and is not sent on
quit events. In RedStatMc it is visible only to workspace owners/admins; other
roles can see the country but not the IP. Operators who do not want IP
collection can set `capture.ip: false` in `config.yml`; the field is then
omitted entirely.

The player name sent on join is display metadata for the dashboard profile. The
UUID remains the identity key, names update on the next join after a rename, and
names are never logged or included in metadata.

For accurate country attribution behind BungeeCord/Velocity, enable the proxy's
IP forwarding (`bungeecord: true` / Velocity modern forwarding) so the socket
address is the player's address. Without forwarding every player can appear to
come from the proxy's country.

## Compatibility

Tested server versions are recorded in
[`docs/SUPPORT_MATRIX.md`](docs/SUPPORT_MATRIX.md) once the
compatibility agent publishes it. Versions without a recorded test are
**untested**, not assumed working.
