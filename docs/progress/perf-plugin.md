# perf-plugin — performance telemetry collector (progress)

Branch: `perf-plugin`. No merge performed.

## Built

- `performance/PerformanceProvider.java`, `TickReading.java`,
  `PaperPerformanceProvider.java`, `FoliaPerformanceProvider.java`: defensive
  provider seam. Paper reads `Bukkit.getTPS/getTickTimes/getAverageTickTime`,
  converts ns → ms and drops invalid values. Folia uses reflection for
  `Server#getRegionTPS(Location)` (plus a no-arg variant) and leaves global
  TPS/MSPT empty. Region keys are world name + chunk coordinates.
- `performance/TickSampler.java`: bounded 600-sample ring buffer, nearest-rank
  P50/P95/P99, min/max, cumulative >50/100/250 ms spike counters, empty/invalid
  handling and continuous off-tick feeding.
- `performance/JvmMetricsCollector.java`: heap used/committed/max/free/utilization,
  non-heap, metaspace, compressed class, separate process/system CPU (null when
  unsupported), process CPU time, uptime, Java version/vendor, processors.
- `performance/GcMetricsCollector.java`: per-collector counts/durations,
  interval deltas with reset clamping, optional long-GC detection.
- `performance/WorldMetricsCollector.java`, `EntityMetricsCollector.java`,
  `ChunkMetricsCollector.java`: opt-in, bounded, off-tick; host/passive/
  villager/item/xp/projectile categories, loaded chunks and block entities.
  Skipped entirely on Folia with an explicit unavailable reason.
- `performance/PerformanceAggregator.java`, `PerformancePayloadBuilder.java`,
  `Availability.java`, `PerformanceSampleQueue.java`, `PerformanceScheduler.java`:
  snake_case payload with only available fields, bounded queue (200), batched
  sends (20), timers for tick/JVM/GC/world/entity/chunk and additive wiring.
- `model/PerformanceSample.java`, `model/PerformanceBatch.java`: JSON models.
- `IngestClient.postJson(...)` and `sendPerformance(...)` reuse the existing
  auth/retry/URL/warning transport; no duplicate HTTP code.
- `ConfigManager`: nine new `performance.*` keys with typed getters.
- `RedstatPlugin`: additive `onEnable`/`onDisable` wiring; `/redstat performance`
  status subcommand; `plugin.yml` usage updated.
- Tests under `src/test/java/com/redstat/plugin/performance/`: TPS extraction,
  ns→ms, percentiles/spikes/bounded buffer, Paper/Folia providers, JVM/GC
  deltas, entity categorization, disabled/Folia collection, snake_case payload,
  config defaults, generic POST and timer/batch behaviour.

## Assumed / left

- The API endpoint is `POST /v1/ingest/performance` with a `{"samples":[...]}`
  envelope, matching the events envelope convention. Confirm against the
  `perf-api` branch at merge time.
- Summary/JVM/GC/world/chunk intervals are configurable; upload uses the
  summary interval and the queue is fixed at 200/20 (no config keys were
  specified for those).
- Region TPS on Folia requires caller-supplied safe `Location` values; the
  production provider supplies none, so it reports `region_tps_unavailable`
  rather than guessing.
- `advanced.enabled=false` is the master gate; entity/chunk toggles apply when
  advanced is on. No real-server verification of the new timers was run in
  this branch.
- Tests were written by inspection; the orchestrator runs targeted verification.

## No key / IP logging

Payloads and warnings contain only aggregate counts, platform metadata and
stable reason tokens. No key, IP, UUID, name, chat or inventory data is read by
the performance subsystem.
