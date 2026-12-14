# Dynasty Window

[![CI](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml/badge.svg)](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml)

A dynasty fantasy football tool for Sleeper leagues. Enter your Sleeper username, pick a dynasty league, and get:

1. **Window projector:** every team's projected strength this season and the next two, with a league rank and a label (Contender, Fringe, Retool, Rebuild).
2. **Trade suggestions:** realistic trades with specific league-mates that help both sides, valued with [FantasyCalc](https://www.fantasycalc.com) market values.

> Status: phase 1 (project scaffold). See the [roadmap](#roadmap).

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
- **Why market-based values:** _phase 2_
- **Lineup weighting (starters vs. bench):** _phase 3_
- **Age curves:** _phase 3_
- **Draft pick valuation:** _phase 3_
- **Window labels and thresholds:** _phase 3_
- **Consolidation premium:** _phase 5_
- **Trade scoring:** _phase 5_
- **Caching and resilience:** _phase 2_

## Known limitations

_To be filled in._ Expected: market values lag behind news, and TE premium and IDP leagues are approximated.

## Roadmap

**Build phases**

- [x] 1. Project scaffold: repo layout, Docker Compose, CI, README skeleton
- [ ] 2. Sleeper and FantasyCalc providers with caching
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
