# Progress — plugin-matrix research agent

Date: 2026-11-23
Branch: `plugin-matrix`

## What was done

- Read `docs/PLAN.md` and `docs/ASSUMPTIONS.md`.
- Attempted the requested PaperMC API v2 endpoints; both returned HTTP 410
  `{"ok":false,"error":"sunset",...}` (v2 disabled 2026-07-01).
- Used the official replacement, the **Fill v3 API** at
  `https://fill.papermc.io/v3`, with a descriptive User-Agent:
  - `/v3/projects/paper` and `/v3/projects/folia` for exact version strings;
  - `/v3/projects/{project}/versions/<version>/builds` for newest build id,
    channel, timestamp and embedded jar URL;
  - `/v3/projects/{project}/versions/<version>` for minimum Java and upstream
    support status.
- Wrote `docs/SUPPORT_MATRIX.md`: 15 released versions (Paper builds, Folia
  builds where published, `— (no Folia build)` otherwise), all `untested`, plus
  12 published RC/pre-release strings in a clearly separated section, scope,
  how to obtain builds, and the note that "supported" claims require Agent E's
  integration results.
- Every build number was read from the API; none were guessed.

## Sources

- `https://fill.papermc.io/v3/projects/paper`
- `https://fill.papermc.io/v3/projects/folia`
- `https://fill.papermc.io/v3/projects/{paper,folia}/versions/<version>/builds`
  (and the version metadata endpoint) for each version in scope
- `https://docs.papermc.io/misc/downloads-service/`
- HTTP 410 sunset response from `https://api.papermc.io/v2/projects/{paper,folia}`

## Limitations / things for the next agent

- Build numbers are a snapshot taken 2026-11-23; upstream builds keep moving.
  Pin the build you test and update the matrix afterwards.
- "Latest build" is the first build returned by the API (any channel). Several
  versions have no `STABLE` build at all; these are marked `ALPHA` or `BETA`.
- PaperMC's upstream `SUPPORTED`/`UNSUPPORTED` status is included only as
  context; it is not plugin support status.
- PaperMC's API does **not** list `1.21.2`, so it is intentionally absent from
  the matrix.
- Folia is published for only 8 of the 15 released versions in scope.
- 26.x jars require Java 25 minimum (1.21 line: Java 21). The project plan says
  Java 21; Java 21 bytecode should load on Java 25, but Agent E must verify on a
  real 26.x server and revisit `docs/ASSUMPTIONS.md` if an incompatibility shows
  up.
- Paper forks are in scope conceptually but have no PaperMC API build numbers;
  no fork downloads are enumerated.
- No real-server testing was done here: all rows are `untested`.
