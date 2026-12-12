# Paper / Folia support matrix — Redstat plugin

**Data retrieved: 2026-11-23.** Build numbers below are taken verbatim from
PaperMC's official downloads API; none are guessed or carried over from memory.

## Scope

- **In scope:** Paper and Folia server jars, plus Paper forks (Purpur, Pufferfish,
  etc.) that expose the standard Bukkit/Paper API. Forks are not published by
  PaperMC's API, so no fork-specific build numbers are listed here — they are
  expected to behave like Paper unless they expose Folia's regionised-server
  class (see `docs/ASSUMPTIONS.md`).
- **Out of scope:** Velocity and BungeeCord/Waterfall proxies, standalone Bukkit
  and Spigot, and Minecraft versions older than 1.21.
- **Version range:** every released Minecraft version from the 1.21 line through
  the newest 26.x release that the API publishes, plus a separate list of
  published pre-release/RC strings for completeness.

## Source and method

The requested PaperMC **API v2** endpoints are no longer available: on
2026-11-23 `https://api.papermc.io/v2/projects/paper` and
`https://api.papermc.io/v2/projects/folia` both returned HTTP 410 with
`{"ok":false,"error":"sunset",...}` (v2 was disabled on 2026-07-01). The
official replacement is the **Fill v3 API** at `https://fill.papermc.io/v3`,
which is what the PaperMC downloads page and its documentation now direct
tooling to use. All data below comes from that API, fetched on 2026-11-23 with
a descriptive `User-Agent` (`redstats-plugin-matrix-research/1.0
(https://github.com/redstats/redstats)`):

| Endpoint | Used for |
| --- | --- |
| `GET /v3/projects/paper` | exact list of published Paper Minecraft versions |
| `GET /v3/projects/folia` | exact list of published Folia Minecraft versions |
| `GET /v3/projects/{paper\|folia}/versions/<version>/builds` | newest build (first element), channel and jar URL |
| `GET /v3/projects/{paper\|folia}/versions/<version>` | minimum Java version and upstream support status |

"Latest build" means the **first build returned** by the builds endpoint (newest
build, any channel); the channel is shown in parentheses. `STABLE` is the
channel PaperMC recommends for production. Some versions have never received a
`STABLE` build — for example `1.21.5`, `1.21.9`, `26.1.1` (Paper) and `1.21.4`,
`1.21.5` (Folia) — so their newest build is `ALPHA` and is marked as such.
`— (no Folia build)` means the version string does not appear in Folia's
published version list at all. "Min. Java" is the API's minimum runtime for that
server jar; it is **not** our plugin's bytecode target.

## Support matrix (released versions)

| Minecraft version | Latest Paper build (channel) | Latest Folia build (channel) | Min. Java | Integration status (Agent E) |
| --- | --- | --- | --- | --- |
| `26.3` | [259](https://fill-data.papermc.io/v1/objects/5efbc6ce4b8e128bfa77fa0d3e79132dfeaaab827abe0f87dd930535e5e489fd/paper-26.3-259.jar) (STABLE) | [26](https://fill-data.papermc.io/v1/objects/99263358903dbc44d4a90d45b5fbb7dfdce532154734489be89a3a94088063dc/folia-26.3-26.jar) (STABLE) | 25 | Paper: **passing** (E4); Folia: untested |
| `26.2` | [135](https://fill-data.papermc.io/v1/objects/ef3dbc68b013deafdbbee3bebf1ba351671ebcda94a8f136809b7532d5ba2fe1/paper-26.2-135.jar) (STABLE) | [7](https://fill-data.papermc.io/v1/objects/128a634192261cd38bb4a5dc54075018a0f896fd6c6f529e37dca6e99e32b3b3/folia-26.2-7.jar) (BETA) | 25 | untested (not run in this pass) |
| `26.1.2` | [74](https://fill-data.papermc.io/v1/objects/1d70b1dab9cf4a6de615209a536f3a45a2186240253c428213ce2188ab95e5f7/paper-26.1.2-74.jar) (STABLE) | [8](https://fill-data.papermc.io/v1/objects/607afd1c3320008e1ffd2eaee6780ace4419d5f8c527b75e79f259be79ebf57b/folia-26.1.2-8.jar) (STABLE) | 25 | untested (not run in this pass) |
| `26.1.1` | [29](https://fill-data.papermc.io/v1/objects/43d08ed52c7af4e9f72769122501a5c15f99c7ace0c428a3eef040fd3f6fdbc5/paper-26.1.1-29.jar) (ALPHA) | — (no Folia build) | 25 | untested (not run in this pass) |
| `1.21.11` | [132](https://fill-data.papermc.io/v1/objects/5ffef465eeeb5f2a3c23a24419d97c51afd7dbb4923ff42df9a3f58bba1ccfba/paper-1.21.11-132.jar) (STABLE) | [14](https://fill-data.papermc.io/v1/objects/f52c408490a0225611e67907a3ca19f7e6da2c6bc899e715d5f46844e7103c39/folia-1.21.11-14.jar) (STABLE) | 21 | Paper: **passing** (E3); Folia: untested |
| `1.21.10` | [130](https://fill-data.papermc.io/v1/objects/158703f75a26f842ea656b3dc6d75bf3d1ec176b97a2c36384d0b80b3871af53/paper-1.21.10-130.jar) (STABLE) | — (no Folia build) | 21 | untested (not run in this pass) |
| `1.21.9` | [59](https://fill-data.papermc.io/v1/objects/aec002e77c7566e49494fdf05430b96078ffd1d7430e652d4f338fef951e7a10/paper-1.21.9-59.jar) (ALPHA) | — (no Folia build) | 21 | untested (not run in this pass) |
| `1.21.8` | [60](https://fill-data.papermc.io/v1/objects/8de7c52c3b02403503d16fac58003f1efef7dd7a0256786843927fa92ee57f1e/paper-1.21.8-60.jar) (STABLE) | [6](https://fill-data.papermc.io/v1/objects/233843cfd5001b6f658fcab549178d694cc37f0277d004ea295de0a94c57278f/folia-1.21.8-6.jar) (STABLE) | 21 | Folia: **passing** (E2, after fix `66f926a`); Paper: untested |
| `1.21.7` | [32](https://fill-data.papermc.io/v1/objects/83838188699cb2837e55b890fb1a1d39ad0710285ed633fbf9fc14e9f47ce078/paper-1.21.7-32.jar) (STABLE) | — (no Folia build) | 21 | untested (not run in this pass) |
| `1.21.6` | [48](https://fill-data.papermc.io/v1/objects/35e2dfa66b3491b9d2f0bb033679fa5aca1e1fdf097e7a06a80ce8afeda5c214/paper-1.21.6-48.jar) (STABLE) | [6](https://fill-data.papermc.io/v1/objects/917a8abaa542c1d0ef0e969693e227a7bfe1c42e671aaa806309e00a64efc234/folia-1.21.6-6.jar) (STABLE) | 21 | untested (not run in this pass) |
| `1.21.5` | [114](https://fill-data.papermc.io/v1/objects/2ae6ae22adf417699746e0f89fc2ef6cb6ee050a5f6608cee58f0535d60b509e/paper-1.21.5-114.jar) (ALPHA) | [12](https://fill-data.papermc.io/v1/objects/ebeb8f2f9e97fd972c89ebc276bc547c6194c6542d3a1884e3cfef7228f69cdb/folia-1.21.5-12.jar) (ALPHA) | 21 | untested (not run in this pass) |
| `1.21.4` | [232](https://fill-data.papermc.io/v1/objects/5ee4f542f628a14c644410b08c94ea42e772ef4d29fe92973636b6813d4eaffc/paper-1.21.4-232.jar) (STABLE) | [6](https://fill-data.papermc.io/v1/objects/dcf2333211c1468c8eddc482bc8549600818cc661a709124a79c752f8fa2ac3a/folia-1.21.4-6.jar) (ALPHA) | 21 | Paper: **passing** (E1); Folia: untested |
| `1.21.3` | [83](https://fill-data.papermc.io/v1/objects/87e973e1d338e869e7fdbc4b8fadc1579d7bb0246a0e0cf6e5700ace6c8bc17e/paper-1.21.3-83.jar) (STABLE) | — (no Folia build) | 21 | untested (not run in this pass) |
| `1.21.1` | [133](https://fill-data.papermc.io/v1/objects/39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9/paper-1.21.1-133.jar) (STABLE) | — (no Folia build) | 21 | untested (not run in this pass) |
| `1.21` | [130](https://fill-data.papermc.io/v1/objects/ab9bb1afc3cea6978a0c03ce8448aa654fe8a9c4dddf341e7cbda1b0edaa73f5/paper-1.21-130.jar) (STABLE) | — (no Folia build) | 21 | untested (not run in this pass) |

Notes on the row set:

- **`1.21.2` is not listed** because PaperMC's API does not publish that version
  for Paper or Folia. It was not skipped by mistake and has not been invented.
- **Folia exists for only 8 of the 15 released versions** in this range, so the
  other rows are explicitly marked `— (no Folia build)`.
- The API also marks most of the 1.21 line as upstream `UNSUPPORTED` (PaperMC no
  longer maintains those Minecraft versions). That is upstream maintenance
  status, **not** a statement about whether our plugin works on them.
- The 26.x line requires **Java 25** minimum while the 1.21 line requires
  **Java 21**. The project plan targets Java 21 bytecode. A Java 25 runtime was
  available (`/usr/lib/jvm/java-25-openjdk-arm64`, arm64), and Agent E ran Paper
  26.3 build 259 on it: the Java 21 bytecode loaded and all assertions passed,
  with no API-level incompatibility observed. `docs/ASSUMPTIONS.md` records this
  verification. This is evidence for that one build only, not for every 26.x row.

## Agent E integration results (2026-11-23)

Real-server runs were performed on **4 build rows**, using the shaded jar
`redstat-1.0.0-all.jar` built locally from this branch. Each run accepted the
EULA and set `api.key: rsk_test`; at the time the API URL was still configurable
and was pointed at `http://127.0.0.1:9` (unreachable, so buffering is
exercised). That key has since been removed and the endpoint is fixed at
`https://api.redstats.pro`; see the README. Each run ran twice (stop + restart),
issued `redstat status`
from the console, and checked plugin enable, absence of Redstat `SEVERE`/stack
traces, masked-key-only output and clean disable. Jars were pinned by build id
and their SHA-256 verified against the Fill API before use.

| ID | Build actually run | Java | load | restart | join/quit | Result |
| --- | --- | --- | --- | --- | --- | --- |
| E1 | Paper 1.21.4 build 232 (STABLE) | 21 | pass | pass | pass (fixture, vhost) | **passing** |
| E2 | Folia 1.21.8 build 6 (STABLE), jar rebuilt from fix `66f926a` | 21 | pass | pass | pass (fixture, vhost) | **passing** |
| E3 | Paper 1.21.11 build 132 (STABLE) | 21 | pass | pass | pass (fixture, vhost) | **passing** |
| E4 | Paper 26.3 build 259 (STABLE) | 25 | pass | pass | pass (fixture, vhost) | **passing** |

Counts after the Folia fix re-verification: **4 passing, 0 failed, 19 untested**
across the 23 released build rows (15 Paper + 8 Folia). By Minecraft version,
4 of 15 released versions had at least one build tested and 11 versions remain
wholly untested. All **12** pre-release/RC rows remain untested. No row is
marked passing without a real run; absence of a test is never a pass.

E2 history and re-verification: the original runs with the pre-fix jar failed —
`onEnable()` logged an `ERROR` plus a Redstat stack trace because the reflective
lookup used the removed `runAtFixedRate(Plugin, Consumer, long, long, TimeUnit)`
signature, and telemetry timers were disabled (`heartbeats=0`). After master
commit `66f926a` switched the lookup to the tick-based signature (with a legacy
TimeUnit fallback), the jar was rebuilt and Folia 1.21.8 b6 was run again on
2026-11-24 with `buffer.max-size-mb: 8`. On both final boots the plugin enabled
with `scheduler=Folia (global region)`, no Redstat `ERROR`/stack trace appeared,
`/redstat status` showed `heartbeats=2` and a masked key only, the synthetic
handshake + join + quit produced correctly normalized vhost events in the 8 MB
disk buffer with no size-cap drops, and shutdown was clean (exit 0). The
throwaway fixture was made Folia-compatible (`folia-supported: true`; handshake
on a plain thread, join/quit via the global region scheduler) for this run.
Full evidence is in `docs/progress/plugin-E.md`.

Full evidence, pinned checksums, log excerpts and the fixture description are in
`docs/progress/plugin-E.md`. The raw logs were written under
`/tmp/opencode/plugin-e-matrix/<build>/logs/` and are not committed.

## Published pre-release versions (not in the main matrix)

These exact version strings also appear in PaperMC's API. They are RCs/previews,
so they are recorded for completeness but excluded from the main support matrix
and should not be used for production support claims. All are `untested`.

| Version string | Latest Paper build (channel) | Folia |
| --- | --- | --- |
| `26.3-rc-3` | [1](https://fill-data.papermc.io/v1/objects/098602998d2676ad8ec36e53b0da3ccb9f5e9b901ddfac9ee5b6fe50a330f6f3/paper-26.3-rc-3-1.jar) (ALPHA) | — (no Folia build) |
| `26.2-rc-2` | [9](https://fill-data.papermc.io/v1/objects/52d1ef0ed78597f5d4bcf1067788cfd009a15f97dc9633fcef2ef10cadae38e1/paper-26.2-rc-2-9.jar) (ALPHA) | — (no Folia build) |
| `1.21.11-rc3` | [31](https://fill-data.papermc.io/v1/objects/213ceae4eb2268fc110a8605c00597ab56fe733ec41a59d06689de178bbec3f9/paper-1.21.11-rc3-31.jar) (ALPHA) | — (no Folia build) |
| `1.21.11-rc2` | [29](https://fill-data.papermc.io/v1/objects/417e9e6fb7cd34245c6a2a5ad4479eea018dc373fe36e74a6224b3652c784723/paper-1.21.11-rc2-29.jar) (ALPHA) | — (no Folia build) |
| `1.21.11-rc1` | [19](https://fill-data.papermc.io/v1/objects/bfd57d33c550fa70a493fc00f30eac275dc4a71fa7f8eaa990ca240ef7024f02/paper-1.21.11-rc1-19.jar) (ALPHA) | — (no Folia build) |
| `1.21.11-pre5` | [16](https://fill-data.papermc.io/v1/objects/b9d820240254e2a2e2f98093d9624cbcb772c441ecdac93e9fb9a10da4ecbff7/paper-1.21.11-pre5-16.jar) (ALPHA) | — (no Folia build) |
| `1.21.11-pre4` | [13](https://fill-data.papermc.io/v1/objects/160ade98b0e697537d47335f9bb8b7c74f4d0b1d9f18f6ad6aba0549d42dd98f/paper-1.21.11-pre4-13.jar) (ALPHA) | — (no Folia build) |
| `1.21.11-pre3` | [6](https://fill-data.papermc.io/v1/objects/5f7079d6ec5862bc03195012eea2f6e0b3cba6922e7cefa0ac660ebf279decda/paper-1.21.11-pre3-6.jar) (ALPHA) | — (no Folia build) |
| `1.21.9-rc1` | [36](https://fill-data.papermc.io/v1/objects/f737c4ce0afd8ca897c5330188634859148419c6c2d2e172c65f581c47430ab1/paper-1.21.9-rc1-36.jar) (ALPHA) | — (no Folia build) |
| `1.21.9-pre4` | [22](https://fill-data.papermc.io/v1/objects/59f2df043a9b186243439398c0dd8ed876e8eacd995f3f667a86406a699b1a27/paper-1.21.9-pre4-22.jar) (ALPHA) | — (no Folia build) |
| `1.21.9-pre3` | [12](https://fill-data.papermc.io/v1/objects/b823c6ff6a11ccbab475bf4e5786ee271fea406331e27d0581387765ccc16bc8/paper-1.21.9-pre3-12.jar) (ALPHA) | — (no Folia build) |
| `1.21.9-pre2` | [7](https://fill-data.papermc.io/v1/objects/f24f81421449bbcf125be5501223bf9faa9a3ef2006b16988be25601c015757e/paper-1.21.9-pre2-7.jar) (ALPHA) | — (no Folia build) |

## How to obtain builds

The Fill v3 builds response embeds a content-addressed download URL; do not
construct jar URLs by hand (the old v2 download URLs return HTTP 410). Every
request must send a non-generic `User-Agent` that includes a contact URL or
email address.

```sh
# Newest STABLE Paper build for a version (first element of the filtered list)
curl -H 'User-Agent: redstat-integration/1.0 (https://github.com/redstats/redstats)' \
  'https://fill.papermc.io/v3/projects/paper/versions/26.3/builds?channel=STABLE'
# jar URL: .downloads["server:default"].url
# sha256:  .downloads["server:default"].checksums.sha256
```

Use the same path with `folia` for Folia. Prefer `STABLE`, verify the jar's
SHA-256 against the embedded checksum before running it, and **pin the build
number** you actually tested rather than auto-updating. Agent E recorded the
pinned build number, jar checksum, Java version and observed result for the four
builds it ran; those values are in `docs/progress/plugin-E.md`.

## Updating this matrix with real test results

The `Integration status (Agent E)` column is the only source of pass/fail claims.
It was populated on 2026-11-23 from the four real-server runs listed above;
every other row stays `untested`. Later agents must not infer support from
`CompatibilityReport.supported` (a static version check) or from upstream
PaperMC release status. Any future pass claim needs its own real-server run plus
a cited log excerpt in a progress document. A row that is absent from a test
run is not a pass.

## Sources

- PaperMC Fill v3 API (`https://fill.papermc.io/v3`), queried 2026-11-23:
  project version lists, per-version build lists and version metadata for
  `paper` and `folia` (exact endpoints listed above). This is the official
  replacement for the sunset v2 API.
- PaperMC downloads service documentation,
  `https://docs.papermc.io/misc/downloads-service/` — documents the Fill v3
  migration, mandatory User-Agent policy and stable-build guidance.
- Direct v2 requests on 2026-11-23 returning HTTP 410 `sunset` (reason for
  using v3 instead of v2).
