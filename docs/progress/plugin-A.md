# Plugin A — event capture (progress)

Branch: `plugin-a-capture`. No merges performed.

## Built

- `capture/DomainUtil.java` — `static String normalize(String raw)`: trim, drop
  scheme/userinfo/path/query, extract hostname (bracketed IPv6 aware),
  lowercase, strip trailing dots and an optional port, reject blank/whitespace
  input. `Vote-Site.Example.COM:25565.` → `vote-site.example.com`.
- `capture/SessionRegistry.java` — `ConcurrentHashMap<UUID,String>`;
  `start(UUID)` generates a fresh UUID session id, `finish(UUID)` removes and
  returns it (null when absent). `size()`, `clear()`.
- `capture/HandshakeHosts.java` — `ConcurrentHashMap<UUID,String>` one-shot
  host hand-off: `store(UUID,String)`, `take(UUID)`, `size()`, `clear()`,
  `instance()`. IP literals are skipped; null/unusable hosts are recorded as
  absence (`take()` returns null, since CHM forbids null values).
  `static String reflectiveHostname(Object)` is the narrow reflective fallback
  (`getServerHostname` / `getHostname`; null on any failure).
- `capture/HandshakeCaptureListener.java` — `@EventHandler(MONITOR)` on Paper's
  `PlayerHandshakeEvent`, reading only `getUniqueId()` and
  `getServerHostname()`. `static void register(Plugin)` gates registration on
  the event class being present and silently no-ops on non-Paper servers.
  Direct getter failure falls back to `HandshakeHosts.reflectiveHostname`.
- `capture/PlayerCaptureListener.java` — `@EventHandler(MONITOR)` on
  `PlayerJoinEvent` (`join`, normalized handshake domain, session started) and
  `PlayerQuitEvent` (`quit`, domain null, session finished). All events go
  through one `enqueue` path to `EventQueue.instance()` in the plugin wiring;
  rejections emit a rate-limited warning. Package-private test seams:
  `RedstatEvent buildJoinEvent(UUID, String host)`,
  `RedstatEvent buildQuitEvent(UUID)`, `void enqueue(RedstatEvent)`.
- Additive wiring only in `RedstatPlugin.onEnable()` at the `// AGENT A` marker:
  imports plus `registerEvents(new PlayerCaptureListener(EventQueue.instance(), warnings()), this)`
  and `HandshakeCaptureListener.register(this)`. `plugin.yml` unchanged.
- Tests under `src/test/java/com/redstat/plugin/capture/`: `DomainUtilTest`,
  `SessionRegistryTest` (incl. concurrent start/finish), `EventQueueTest`
  (exact JSON fields, no `ip`, bounded queue drop counting on `new EventQueue(1)`),
  `HandshakeHostsTest`, `PlayerCaptureListenerTest` (builders + real
  Bukkit join/quit events with a proxy `Player`).
- `./gradlew build` green (34 tests total, 21 new).

## Assumed

- Paper exposes the handshake event as
  `com.destroystokyo.paper.event.player.PlayerHandshakeEvent` with
  `getServerHostname()`; verified with `javap`/`jar tf` on the cached paper-api
  jars for 1.21.1, 1.21.4, 1.21.11 and 26.3 — the brief's `io.papermc...`
  package does not exist in those jars.
- The event's unique id matches `player.getUniqueId()` at join. With proxy UUID
  rewriting it may not; then no domain is attached (null), never an IP.
- `getServerHostname()` can be rewritten to an address by some proxies; the
  IP-literal guard in `HandshakeHosts.store` drops those values.
- Domain normalization mirrors the API for hostnames/ports. For IPv6 literals
  we keep the full address (the API's `:digits` strip would truncate it); the
  API re-normalizes `domain` on ingest, so stored keys remain server-authored.
- A quit without a recorded join (plugin enabled mid-session) still emits a
  valid event with a freshly generated session id and a rate-limited warning.
- No plugin.yml changes were needed; no config/scheduler APIs were used.

## Left (for later agents / orchestrator)

- No HTTP, disk buffer, heartbeat or commands in this branch (Agents B/C).
- No real-server verification of handshake UUID parity behind Velocity/Bungee
  (Agent E); matrix rows remain untested.
- Server lifecycle capture (`server_join`/`server_quit`/`switch`) was explicitly
  out of scope for this phase.
- No merge performed; branch `plugin-a-capture` only.

## Handoff names (exact)

- `com.redstat.plugin.capture.DomainUtil.normalize(String)`
- `com.redstat.plugin.capture.SessionRegistry`: `start(UUID)`, `finish(UUID)`, `size()`, `clear()`
- `com.redstat.plugin.capture.HandshakeHosts`: `instance()`, `store(UUID,String)`, `take(UUID)`, `size()`, `clear()`, `reflectiveHostname(Object)` (package-private)
- `com.redstat.plugin.capture.HandshakeCaptureListener`: `register(Plugin)`, `onHandshake(PlayerHandshakeEvent)`, constructor `(HandshakeHosts)` (package-private)
- `com.redstat.plugin.capture.PlayerCaptureListener`: constructors `(EventQueue, WarningLogger)` and `(EventQueue, WarningLogger, SessionRegistry, HandshakeHosts)`, `onJoin(PlayerJoinEvent)`, `onQuit(PlayerQuitEvent)`, `buildJoinEvent(UUID,String)`, `buildQuitEvent(UUID)`, `enqueue(RedstatEvent)`
- Events land in `com.redstat.plugin.queue.EventQueue.instance()`; Agent B drains via `drain(int)`.
