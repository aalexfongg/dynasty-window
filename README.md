# Dynasty Window

[![CI](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml/badge.svg)](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml)

A dynasty fantasy football tool for Sleeper leagues. Enter your Sleeper username, pick a dynasty league, and get:

1. **Window projector:** every team's projected strength this season and the next two, with a league rank and a label (Contender, Fringe, Retool, Rebuild).
2. **Trade suggestions:** realistic trades with specific league-mates that help both sides, valued with [FantasyCalc](https://www.fantasycalc.com) market values.

> Status: phase 2 (Sleeper and FantasyCalc providers). See the [roadmap](#roadmap).

## Architecture

```mermaid
flowchart LR
    user([Browser]) --> web[React + Vite frontend]
    web -->|REST /api| api[Spring Boot API<br/>Java 21]
    api --> db[(PostgreSQL<br/>league + value caches)]
    api -->|REST, optional| analytics[FastAPI analytics<br/>Python 3.12]
    api -->|LeagueProvider| sleeper[Sleeper API]
    api -->|ValueProvider| fc[FantasyCalc values]
    refresh[Daily refresh Lambda<br/>EventBridge schedule] --> db
    refresh --> sleeper
    refresh --> fc
```

- **api/**: the core. Window projector and trade engine live here so the app works without the analytics service.
- **analytics/**: Monte Carlo season simulation and the trade acceptance model (stretch phases).
- **web/**: league picker, window projector chart and table, trade suggestions.
- **infra/**, **lambda/**: AWS CDK (Java) and the daily cache refresh job (phase 6).

## Quickstart

Requirements: Docker with Compose v2.

```bash
cp .env.example .env
docker compose up --build
```

| Service | URL |
|---|---|
| Frontend | http://localhost:5173 |
| API | http://localhost:8080 |
| API docs (Swagger UI) | http://localhost:8080/swagger-ui.html |
| Analytics docs | http://localhost:8000/docs |

### API endpoints so far

| Endpoint | What it returns |
|---|---|
| `GET /api/users/{username}/leagues?season=` | A Sleeper user's leagues, dynasty leagues first (season defaults to the current one) |
| `GET /api/leagues/{leagueId}` | League settings, teams with owners, pick ownership for the next three drafts, and the value format used |
| `GET /api/data-sources` | When the player catalog and each value format last refreshed |

### Running services without Docker

```bash
# API (needs a Postgres; tests start their own with Testcontainers)
cd api && ./gradlew bootRun
cd api && ./gradlew test

# Analytics
cd analytics && uv sync && uv run uvicorn app.main:app --reload
cd analytics && uv run pytest

# Frontend (proxies /api to localhost:8080)
cd web && npm install && npm run dev
cd web && npm test
```

## Repository layout

```
api/         Spring Boot 4 REST API (Gradle, Flyway, springdoc-openapi)
analytics/   FastAPI service (uv, pytest, ruff)
web/         React + TypeScript (Vite, Vitest, oxlint)
infra/       AWS CDK app (phase 6)
lambda/      Daily cache refresh job (phase 6)
.github/     CI workflow
```

## Design decisions

_To be filled in as each phase lands._

- **Tech choices:** Spring Boot 4.2 on Java 21 (Spring Boot 3.5's open-source support ended in June 2026), Gradle Kotlin DSL, a monorepo so one CI run tests the whole system.
- **Why market-based values:** FantasyCalc values are derived from real trades in thousands of other dynasty leagues, so they reflect what managers actually pay rather than one analyst's rankings. That matters for a trade finder, because a suggestion is only useful if the other side would accept it. Values are fetched per format (1QB vs. superflex, team count, PPR) because a QB is worth far more in superflex.
- **Provider interfaces:** the projector and trade engine only see `LeagueProvider` and `ValueProvider`, which return domain objects (`League`, `Team`, `DraftPick`, `Trade`, `Player`, `ValueSnapshot`), never raw JSON. Swapping FantasyCalc for another value source means one new class and one bean change in `ProviderConfig`.
- **Format mapping:** `ValueProvider.formatFor(league)` maps a league to FantasyCalc's parameters: superflex or 2+ QB slots means `numQbs=2`, team count rounds to the nearest supported size (10, 12, 14; configurable), and reception points round to 0, 0.5 or 1. Anything rounded, plus TE premium and IDP (which FantasyCalc doesn't model), is returned as a list of plain-English approximations for the UI.
- **Lineup weighting (starters vs. bench):** _phase 3_
- **Age curves:** _phase 3_
- **Draft pick valuation:** _phase 3_
- **Window labels and thresholds:** _phase 3_
- **Consolidation premium:** _phase 5_
- **Trade scoring:** _phase 5_
- **Caching and resilience:** each upstream gets its own `ResilientHttpClient` with connect and read timeouts, and retries with exponential backoff (300 ms, then 600 ms) for timeouts, connection errors, 429 and 5xx only. A 404 or bad request fails fast. Data is cached in Postgres at two levels:
  - *Daily datasets* (the ~5 MB Sleeper player catalog, and FantasyCalc values per format) are fetched at most once a day, stored in typed tables, and kept in memory. Page loads never call FantasyCalc directly.
  - *League data* (rosters, owners, traded picks, transactions) is cached as raw JSON with short TTLs (15 minutes for rosters and picks, 1 hour for the rest), since it changes during the season.

  When a source is down, the last good copy is served and marked `stale`, and every response carries a `freshness` block (`asOf`, `ageSeconds`, `stale`) so the UI can say how old the data is. After a failure the client cools down for 2 minutes, serving cached data immediately rather than making every request wait through retries. With nothing cached, the API returns a 503 problem response naming the source. `GET /api/data-sources` shows when each daily dataset last refreshed and whether the last attempt failed. All timeouts, TTLs and retry settings live in `application.yml`.
- **Value snapshots:** every FantasyCalc refresh appends a dated row to `value_snapshot` rather than overwriting, and old snapshots are pruned after 7 days. Rising/falling values later only need a longer retention window and a query, not a schema change.
- **Testing against recorded responses:** `scripts/record_fixtures.py` records real Sleeper and FantasyCalc responses (with usernames, team names and IDs replaced by fake ones) into `api/src/test/resources/fixtures`. Tests replay them through WireMock, so they check the real response shapes without network access. The "Record fixtures" GitHub Actions workflow re-records them when a shape changes.

## Known limitations

- Market values lag behind news by up to a day: values refresh daily, and FantasyCalc's own values follow trades, which follow news.
- TE premium and IDP leagues are approximated with the closest standard format, and the UI says so.
- FantasyCalc's values endpoint is unofficial and undocumented, so it could change without notice. The provider is isolated behind `ValueProvider`, and an empty or malformed response keeps the previous snapshot instead of wiping values.

## Roadmap

**Build phases**

- [x] 1. Project scaffold: repo layout, Docker Compose, CI, README skeleton
- [x] 2. Sleeper and FantasyCalc providers with caching
- [ ] 3. Window projector: lineup optimizer, age curves, pick valuation, labels, API endpoint
- [ ] 4. Frontend: league picker and window projector chart
- [ ] 5. Trade suggestion engine, API endpoint, and UI
- [ ] 6. AWS deployment: Lambda refresh job, infrastructure as code, hosted API and frontend
- [ ] 7. Stretch: Monte Carlo season simulation, then a trade acceptance-likelihood model

**Later ideas**

- Rising and falling player values from daily snapshots, with buy-low and sell-high signals
- League-mate profiles: trade frequency, positional tendencies, activity
- Roster cut and taxi squad advisor
- Position scarcity map across the league
- Trade review: grading past league trades at today's values
- Alerts and a weekly email report

## Credits

Player and pick values come from [FantasyCalc](https://www.fantasycalc.com). League data comes from the public [Sleeper API](https://docs.sleeper.com). This project is not affiliated with either.

## License

[MIT](LICENSE)
