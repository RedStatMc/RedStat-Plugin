# Plugin geo — player IP capture (progress)

Branch: `geo-plugin`. No merges performed.

## Built

- `config/ConfigManager.java` — new default `capture.ip = true` in the canonical
  defaults map and typed getter `isCaptureIp()`. Existing user values are not
  overwritten by `load()`, so operators can opt out.
- `model/RedstatEvent.java` — appended optional canonical field
  `@SerializedName("ip") String ip`. Gson omits it when null. All previous
  constructors remain and delegate with a null IP; new constructors accept an
  IP (both `..., domain, ip, metadata` and `..., domain, metadata, ip` shapes).
  The compact constructor nulls the IP for any non-`join` type, so quit events
  can never serialize an `ip` key.
- `capture/PlayerCaptureListener.java` — on join, when `config.isCaptureIp()`
  is true, reads only `player.getAddress()` → `InetSocketAddress.getAddress()
  .getHostAddress()` and attaches it to the join event. Unavailable or thrown
  addresses become null; the value is never logged and never put in metadata.
  Quit events always carry a null IP. Preserved the old constructors (no config
  means the `capture.ip=true` default) and added `(EventQueue, WarningLogger,
  ConfigManager)` plus a five-arg constructor that also takes config.
- `RedstatPlugin.onEnable()` — passes the loaded `ConfigManager` to the
  listener so `capture.ip=false` takes effect at runtime.
- `ingest/DiskBuffer.java` — join IP survives the on-disk buffer/requeue path;
  a `ip` key on a buffered non-join event is dropped while parsing.
- Tests: config default/getter/disable (unit + YAML round-trip), event JSON
  with/without IP (IPv4 and IPv6), metadata untouched, quit never has IP,
  proxy-`Player` listener capture with enabled/disabled config, unresolved and
  missing addresses, disk-buffer IP preservation, and explicit log-capture
  assertions that the IP never appears in any warning message.
- Docs: `README.md` config reference gained `capture.ip` plus a short privacy
  note (country attribution only; visible only to workspace owners/admins).
  `docs/ASSUMPTIONS.md` records the reversed IP rule and the join-only contract.

## Verification

- `./gradlew build --offline --no-daemon -q` — green.
- 129 tests: 128 passed, 1 skipped (`ApiCompatibilityIT` requires
  `REDSTAT_COMPAT_BASE_URL`/`REDSTAT_COMPAT_KEY`), 0 failures.
- Java 21 toolchain/`--release`, no new dependencies, no IP in log messages.

## Assumed

- `Player#getAddress()` returns the socket `InetSocketAddress` on Paper and
  Folia stubs used by Gradle; proxy integrations that hide it send no IP.
- `InetAddress.getHostAddress()` may expand IPv6 literals (e.g. `2001:db8::1`
  becomes `2001:db8:0:0:0:0:0:1`); the expanded form is a valid IPv6 string.
- The API agent adds the canonical `EventIn.ip` field in parallel; this branch
  emits it on joins only, so an API that still rejects extras would reject only
  IP-bearing joins. The compatibility IT is skipped by default here.

## Left (for orchestrator)

- No merge performed; branch `geo-plugin` only.
- No real-server/proxy verification of address visibility behind Velocity/Bungee.
- API/frontend sides are owned by the other geo agents.

## Handoff names (exact)

- `com.redstat.plugin.config.ConfigManager.isCaptureIp()`
- `com.redstat.plugin.model.RedstatEvent.ip()`
- `com.redstat.plugin.capture.PlayerCaptureListener`: constructors
  `(EventQueue, WarningLogger)`, `(EventQueue, WarningLogger, ConfigManager)`,
  `(EventQueue, WarningLogger, SessionRegistry, HandshakeHosts)`,
  `(EventQueue, WarningLogger, SessionRegistry, HandshakeHosts, ConfigManager)`;
  `buildJoinEvent(UUID, String, String ip)` (package-private).
