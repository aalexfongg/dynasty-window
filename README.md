# Dynasty Window

[![CI](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml/badge.svg)](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml)

A dynasty fantasy football tool for Sleeper leagues. Enter your Sleeper username, pick a dynasty league, and get:

1. **Window projector:** every team's projected strength this season and the next two, with a league rank and a label (Contender, Fringe, Retool, Rebuild).
2. **Trade suggestions:** realistic trades with specific league-mates that help both sides, valued with [FantasyCalc](https://www.fantasycalc.com) market values.

> Status: phase 6 (AWS deployment as code: CDK app, refresh Lambda, deploy workflow). See the [roadmap](#roadmap).

| League picker | Window projector (phone) | Team detail |
|---|---|---|
| ![League picker](docs/screenshots/picker-desktop.png) | ![Window projector on a phone](docs/screenshots/projector-phone.png) | ![Team lineup sheet](docs/screenshots/team-sheet-phone.png) |

![Window projector on desktop](docs/screenshots/projector-desktop.png)

| Trade ideas | A trade card on a phone |
|---|---|
| ![Trade ideas on desktop](docs/screenshots/trades-desktop.png) | ![Trade card with details on a phone](docs/screenshots/trade-card-phone.png) |

_Screenshots use the recorded fixture league (fake team and manager names). Regenerate with `cd web && npm run screenshots`._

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
- **lambda/**: the daily cache refresh job, which reuses the API's providers and stores.
- **infra/**: the AWS CDK app (Java) that deploys everything; see [Deploying to AWS](#deploying-to-aws).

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

### Troubleshooting

- **The API exits with `FATAL: password authentication failed for user "dynasty"`.** Postgres sets its password only when it first creates the `pgdata` volume, so a volume made with one password rejects the API after `.env` changes it (for example, running the stack once and then copying `.env.example`). Reset the local database, which only holds caches that are refetched:

  ```bash
  docker compose down -v
  docker compose up --build
  ```

- **New pages or endpoints are missing after pulling.** Rebuild the images with `docker compose up --build`; a plain `docker compose up` reuses the old API image.

### API endpoints so far

| Endpoint | What it returns |
|---|---|
| `GET /api/users/{username}/leagues?season=` | A Sleeper user's leagues, dynasty leagues first (season defaults to the current one) |
| `GET /api/leagues/{leagueId}` | League settings, teams with owners, pick ownership for the next three drafts, and the value format used |
| `GET /api/leagues/{leagueId}/projection` | Every team's projected strength, rank and window label for this season and the next two, with optimal lineups, counted picks, reasons for each label, and data freshness per source |
| `GET /api/leagues/{leagueId}/trades?rosterId=` | Win-win trade ideas for your roster: both sides, each team's window-weighted gain, fairness with the consolidation premium, plain-English reasons, plus every team's positional depth and manager trade profile |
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
cd web && npm test        # Vitest component and unit tests
cd web && npm run e2e     # Playwright smoke test (builds, then runs picker -> projector on phone and desktop)

# Refresh Lambda (tests use Testcontainers; DB_URL etc. to run against your local Postgres)
cd lambda && ./gradlew build

# Infrastructure (no AWS account needed for tests or synth)
cd infra && ./gradlew test
cd infra && npm ci && npx cdk synth --quiet   # after building lambda and web
```

## Deploying to AWS

Everything is defined in a Java CDK app in [`infra/`](infra/). CI synthesizes it and runs assertion tests on the
templates on every push; nothing is deployed until you run the "Deploy to AWS" workflow (or `cdk deploy`) yourself.

```mermaid
flowchart LR
    user([Browser]) --> cf[CloudFront]
    cf -->|/*| s3[(S3<br/>React build)]
    cf -->|/api/*| apigw[API Gateway<br/>HTTP API]
    apigw -->|VPC link +<br/>Cloud Map| api[ECS Fargate<br/>Spring Boot API]
    subgraph VPC
      api
      lambda[Refresh Lambda<br/>Java 21]
      nat[NAT instance<br/>t4g.nano]
      rds[(RDS PostgreSQL<br/>db.t4g.micro)]
    end
    eb[EventBridge<br/>daily 10:00 UTC] --> lambda
    api --> rds
    lambda --> rds
    api --> nat
    lambda --> nat
    nat --> ext[Sleeper + FantasyCalc]
    sm[Secrets Manager<br/>DB credentials] -.-> api
    sm -.-> lambda
```

### What you need

1. **An AWS account** and a region (the steps assume `us-east-1`). New accounts get up to $200 in credits. If you
   signed up on the *Free plan*, consider upgrading to the *Paid plan*: the credits still apply, and the Free plan
   can limit which services and settings you can use. Either way, create a monthly budget alert in the Billing
   console first.
2. **AWS CLI access as an administrator, once**, for the bootstrap step below (IAM Identity Center or a temporary
   admin user; delete any access keys afterwards).
3. **Node.js 22 and Java 21** locally for the one-time steps. Docker is only needed if you deploy from your laptop
   instead of from GitHub Actions.

### One-time setup

```bash
cd infra && npm ci
# Creates the CDK staging bucket, ECR repository and deploy roles in your account.
npx cdk bootstrap aws://<ACCOUNT_ID>/us-east-1
# Creates the GitHub OIDC provider and a deploy role that only this repo's production environment can assume.
# (If your account already has a GitHub OIDC provider, add -c existingGithubOidcProviderArn=<its ARN>.)
npx cdk deploy DynastyWindow-GitHubDeployRole
```

Then in GitHub, under **Settings > Environments**, create an environment named `production` (optionally with
yourself as a required reviewer) and add these environment variables:

| Variable | Value |
|---|---|
| `AWS_DEPLOY_ROLE_ARN` | The `DeployRoleArn` output of the stack above |
| `AWS_REGION` | `us-east-1` (or your region) |
| `ALERT_EMAIL` | Optional: where refresh failures are emailed (confirm the subscription email AWS sends) |

No AWS keys are stored in GitHub: the workflow exchanges a short-lived GitHub OIDC token for credentials of that
role, and the role can only assume the CDK bootstrap roles.

### Deploy

Run **Actions > Deploy to AWS > Run workflow**. It builds the Lambda zip and the frontend, then `cdk deploy`
builds the API image (on an arm64 runner, to match Graviton), pushes it to ECR, and creates or updates the stack.
The first deploy takes about 15 to 20 minutes, mostly RDS and CloudFront. The site URL is the `SiteUrl` output
and is in the run's summary.

From a laptop instead: build `lambda` (`./gradlew lambdaZip`) and `web` (`npm run build`), then
`cd infra && npx cdk deploy DynastyWindow`. On an x86 machine Docker needs arm64 emulation (Docker Desktop has it).

To refresh the caches right away instead of waiting for 10:00 UTC:
`aws lambda invoke --function-name <RefreshFunctionName output> out.json && cat out.json`.

### Cost

Approximate us-east-1 list prices for the always-on pieces, before credits:

| Resource | Monthly |
|---|---|
| RDS PostgreSQL db.t4g.micro, single-AZ, 20 GB gp3 | ~$14 |
| Fargate, 1 task, 0.25 vCPU / 1 GB, Graviton | ~$8.50 |
| NAT instance (t4g.nano) and its public IPv4 address | ~$7.50 |
| Secrets Manager (1 secret), CloudWatch logs and alarm | ~$1 |
| HTTP API, CloudFront, S3, Lambda, EventBridge | ~$0 at portfolio traffic (per-request pricing and free allowances) |
| **Total** | **~$31** |

$200 of credits covers roughly six months. To spend less:

- **Pause the API** with `-c apiDesiredCount=0` on the next deploy (saves the Fargate cost; the site shows an error
  until you scale back to 1).
- **Stop the database** from the RDS console when you're not demoing. AWS restarts it automatically after 7 days.
- **Tear it all down** with `npx cdk destroy DynastyWindow`. RDS keeps a final snapshot (delete it in the console
  if you don't want it); everything else is removed. Old API images pile up in the CDK ECR repository; `npx cdk gc`
  cleans them up.

## Repository layout

```
api/         Spring Boot 4 REST API (Gradle, Flyway, springdoc-openapi)
analytics/   FastAPI service (uv, pytest, ruff)
web/         React + TypeScript (Vite, TanStack Query, Recharts, Vitest, Playwright, oxlint)
infra/       AWS CDK app in Java (VPC, RDS, Fargate, Lambda, CloudFront) with assertion tests
lambda/      Daily cache refresh Lambda (Java 21, Gradle composite build on api/)
.github/     CI workflow
```

## Design decisions

_To be filled in as each phase lands._

- **Tech choices:** Spring Boot 4.2 on Java 21 (Spring Boot 3.5's open-source support ended in June 2026), Gradle Kotlin DSL, a monorepo so one CI run tests the whole system.
- **Why market-based values:** FantasyCalc values are derived from real trades in thousands of other dynasty leagues, so they reflect what managers actually pay rather than one analyst's rankings. That matters for a trade finder, because a suggestion is only useful if the other side would accept it. Values are fetched per format (1QB vs. superflex, team count, PPR) because a QB is worth far more in superflex.
- **Provider interfaces:** the projector and trade engine only see `LeagueProvider` and `ValueProvider`, which return domain objects (`League`, `Team`, `DraftPick`, `Trade`, `Player`, `ValueSnapshot`), never raw JSON. Swapping FantasyCalc for another value source means one new class and one bean change in `ProviderConfig`.
- **Format mapping:** `ValueProvider.formatFor(league)` maps a league to FantasyCalc's parameters: superflex or 2+ QB slots means `numQbs=2`, team count rounds to the nearest supported size (10, 12, 14; configurable), and reception points round to 0, 0.5 or 1. Anything rounded, plus TE premium and IDP (which FantasyCalc doesn't model), is returned as a list of plain-English approximations for the UI.
- **Window projector:** `WindowProjector` is a pure function of the league, rosters, picks, player catalog and value snapshot, so it is tested with small hand-built leagues and no network. `ProjectionService` loads the inputs through the providers (cached) and the controller adds freshness. All tuning lives in [`projector.yml`](api/src/main/resources/projector.yml) and can be overridden with environment variables (e.g. `PROJECTOR_BENCH_WEIGHT=0.25`). For each team and season:

  ```
  strength = sum(starter values) + bench weight x sum(bench values) + pick weight x sum(counted pick values)
  ```

  where every player value is today's FantasyCalc value adjusted by the age curve for that season. The projection covers the league's season and the next two, or starts a year later once the league's season is complete.
- **Lineup weighting (starters vs. bench):** starters count at full value and bench players at 0.2 by default (0.15 to 0.3 is sensible). Bench players matter for injuries, byes and trades, but they don't score, so a deep bench shouldn't outrank a better starting lineup. The lineup itself is optimal, not slot-by-slot greedy: `LineupOptimizer` goes through players from most to least valuable and starts each one if the current starters can be rearranged to make room (an augmenting path). Players who can start together form a transversal matroid, so this greedy is provably optimal, even with overlapping flex slots (WR/RB and WR/TE flex in the same league) where filling one slot at a time fails. FLEX, SUPER_FLEX, WRRB_FLEX and REC_FLEX are all supported; a final pass lists each starter in their natural slot (the best RB in RB, not FLEX) without changing the total.
- **Age curves:** each position has a value level by age with 1.0 at the peak, interpolated linearly between configured ages. A player's value N seasons out is `today's value x level(age + N) / level(age)`, so the curve only describes change and the market still decides how good the player is. Defaults: RBs peak 23 to 26 and fall to 0.55 by 29; WRs develop until 25, hold to 29 and then decline; QBs hold from 27 into their mid-30s; TEs develop slowest and peak 25 to 30. Young players can gain value, unknown ages and positions without a curve (K, DEF, IDP) keep theirs.
- **Draft pick valuation:** picks are priced with FantasyCalc's generic pick values. For the next draft, the tier (Early, Mid, Late) comes from the original team's projected rank this season, computed from players only so that pick values can't feed back into the ranks they depend on: the weakest third of the league picks Early, the strongest third Late. Later drafts use the untiered price, since a finish two years out is mostly noise. A pick counts at 0.5 of its value (configurable) from the season of its draft onward, because the rookie it becomes stays on the roster but may or may not start.
- **Window labels and thresholds:** the tier comes from this season's rank, with thresholds as fractions of the league so they work for any size (12 teams: ranks 1 to 4 Contender, 5 to 6 Fringe, 7 to 9 Retool, 10 to 12 Rebuild). Moving at least a quarter of the league (3 spots in 12 teams) between the first and last projected seasons adds a trend: "Contender (closing window)", "Rebuild (on the rise)". Ranks rather than raw strength keep labels comparable across formats. Every label comes with plain-English reasons (rank, trend, and lineup age or draft capital when they stand out) so the UI can explain it.
- **API shape for the frontend:** `GET /api/leagues/{id}/projection` returns teams sorted by this season's rank, each with a `seasons` array that is ready to plot as one series per team, the optimal lineup, bench and counted picks for each season, and a `window` with tier, trend, label and reasons. `freshness` is as old as the oldest input and `sources` breaks it down (league, players, values), so the UI can show exactly what is stale. Design direction for the phase 4 UI is in [docs/frontend-design.md](docs/frontend-design.md).
- **Frontend:** React 19 + TypeScript on Vite, dark and mobile-first, following [docs/frontend-design.md](docs/frontend-design.md). Two routes: the league picker (`/`) and the projector (`/leagues/:id?user=`). Choices worth knowing:
  - *Server state in TanStack Query, not a global store.* Every screen is a view of API data, so the cache is the store: results are cached per username and league, shown instantly on revisits and refreshed in the background after five minutes. Retries skip 4xx responses (an unknown username won't appear on a second try) because the API already retries upstream calls with backoff.
  - *Errors come from the API's problem responses.* `ApiError` carries the RFC 9457 `detail` text from `ApiExceptionHandler`, so "Sleeper is unavailable right now" is written once, in Java, and shown as-is.
  - *Freshness is always visible.* The footer shows data age (recomputed from `asOf`, so it keeps ageing while the page is open), a calm banner names the source that was down when `stale` is set, and `valueFormat.approximations` (TE premium, IDP, rounded team counts) appear as an info notice. FantasyCalc is credited on every page.
  - *An emphasis chart, not a rainbow.* Twelve categorical colors can't be told apart, so your line is the accent color, the team you hover or tap is a second hue, and the rest are gray. A row of team buttons under the chart doubles as the legend and the keyboard way to highlight a line, and the standings table is the accessible equivalent of the chart. Lines draw in once and morph between strength and rank; highlighting doesn't replay the animation.
  - *One component, two layouts.* The standings render as a sortable table with a sticky header and first column, or as stacked cards, and a CSS container query picks whichever fits its container. Your team is pinned first in both.
  - *Platform features over libraries.* The team sheet is a small hand-written bottom sheet (drag to snap between half and full height, drag down to dismiss, Escape and focus return) that becomes a side panel on wide screens; the league card title morphs into the page title with the View Transitions API; `prefers-reduced-motion` turns off shimmer, draw-in and transitions.
  - *Tested against real API output.* The frontend fixtures in `web/src/test/fixtures` are written by `FrontendFixturesWriter`, which runs the real controllers on the recorded Sleeper and FantasyCalc responses, so a change to the API's JSON shows up as a frontend fixture diff. Vitest covers formatting, sorting and the pages; a Playwright smoke test runs picker to projector in Chromium at phone and desktop sizes with the API mocked in the browser.
  - *The projector loads on demand, without a waterfall.* Recharts is most of the JavaScript, so the projector route is code-split and the picker stays light. The picker prefetches that code once your leagues appear, and the route's loader starts the projection request while the code downloads rather than after the page renders. The API gzips JSON (`server.compression`), which shrinks a projection from about 220 KB to about 20 KB. Lighthouse (mobile, production build with compression, API stubbed with the fixtures): picker 99 performance / 100 accessibility, projector deep link 90 / 100.
- **Win-win first:** a trade is only suggested if it raises *both* teams' window-weighted strength by at least 0.25%. Both rosters are re-scored with the projector's own lineup optimizer, age curves, bench weight and pick weight for all three seasons, so a trade is judged the same way the standings are. Both sides can gain at once because value isn't the same everywhere: a 7,000 WR on your bench counts 0.2, but in a thin team's empty FLEX it counts 1.0, and a 28-year-old RB is worth more to a contender's next season than to a rebuilder's third.
- **Window-weighted strength:** each team weights this season and the next two by its window tier (`trades.yml`): Contender 0.6 / 0.3 / 0.1, Fringe 0.45 / 0.35 / 0.2, Retool 0.25 / 0.4 / 0.35, Rebuild 0.1 / 0.35 / 0.55. Because picks only count from their draft season and young players hold value on the age curves, these weights are what make rebuilders value picks and youth and contenders value proven veterans. On top of that, a *window fit* score (-1 to 1) rewards trades that send picks and players 24 or younger to rebuild and retool teams and players past 24 to contenders, and penalizes the reverse.
- **Positional depth decides who trades with whom:** for QB, RB, WR and TE, each team's dedicated starters are compared with the league median at each slot (your RB2 against the median RB2), and a *startable backup* is a bench player worth at least 60% of the median last starter at that position. A group is THIN when its starters fall 10% or more short of the medians or it has no startable backup, and DEEP with two or more startable backups. Candidate pools only offer what a team can spare (players benched now or in its window season, or starters where it is deep) and never at a position where the other team is already deep. Two hard rules follow: a team already deep at a position can't take on more players there than it sends, and no trade can leave a team with fewer than one startable backup at a position (or fewer than it had). Partners are ranked by *complementarity*: your need at each position times their depth there, plus the reverse, so if you're thin at QB and deep at WR/RB, a partner deep at QB and thin at WR/RB scores highest.
- **Candidate generation without brute force:** each side's pool is capped at its 8 most valuable spare players and 3 best picks, then 1-for-1, 2-for-1, 1-for-2 and 2-for-2 combinations are formed (throw-ins under 20% of their partner asset are skipped). A cheap value-range check (fairness ≥ 0.80 after the premium) runs before any lineup is re-optimized, and partners are searched in parallel. On the recorded 12-team league this takes about 0.6 s per request. Among a partner's trades, one that only adds a filler to a better-scoring trade is dropped, and the same package is shown to at most two partners.
- **Consolidation premium:** summed values treat 4,000 + 4,000 as equal to 8,000, but managers don't, because roster spots are limited and only one player fills a lineup slot. The side sending the best asset in the deal is credited `premium = maxPremium x min(1, gap / fullPremiumGap) x best`, where `gap` is how far the best asset stands above the best piece coming back. With the defaults (15%, full at a 40% gap) an 8,000 star for two 4,000s earns +1,200, 8,000 for 6,000 + 2,000 earns +750, and an even swap earns nothing. Fairness is the smaller adjusted side over the larger. The worked examples are unit tests (`ConsolidationPremiumTest`).
- **Trade scoring:** `score = 0.5 x your gain % + 0.3 x min(acceptance, 2) + 0.2 x fairness points + 0.15 x complementarity`, where `acceptance = partner gain % + window fit + trade-history nudge` stands in for how likely they are to say yes, and fairness points run from 0 at the 0.80 floor to 5 at an even trade. Acceptance is capped because once a partner gains comfortably, more of their gain doesn't make the deal better for you; without the cap the top ideas were lopsided gifts. Every suggestion carries reasons, for example "They're rebuilding and thin at RB (RB2 below the league median); Dylan Sampson is spare on your roster."
- **Manager trade profiles:** Sleeper starts a new league ID each season and links it with `previous_league_id`, so the trade service walks that chain (up to 10 seasons), reads every week's transactions, and attributes each trade to the Sleeper *user* who owned the roster that season. A manager's history follows them, and an orphan takeover starts clean. Profiles record only counts and ages at the time of the trade (trade frequency, picks bought vs. sold, positions bought and sold, average age in vs. out), never values: FantasyCalc only knows today's prices, and judging a 2023 trade by 2026 values measures hindsight, not the manager. The profile is a light nudge, capped at ±0.75 acceptance points and requiring at least two trades behind any tendency, and it shows up in reasons such as "They've traded for 4 picks before." Finished seasons never change, so their transactions are cached for 7 days; if any part of the history can't be loaded, the walk stops, suggestions still return, and the UI says the history is partial. A trained acceptance model replaces this nudge in phase 7.
- **Caching and resilience:** each upstream gets its own `ResilientHttpClient` with connect and read timeouts, and retries with exponential backoff (300 ms, then 600 ms) for timeouts, connection errors, 429 and 5xx only. A 404 or bad request fails fast. Data is cached in Postgres at two levels:
  - *Daily datasets* (the ~5 MB Sleeper player catalog, and FantasyCalc values per format) are fetched at most once a day, stored in typed tables, and kept in memory. Page loads never call FantasyCalc directly.
  - *League data* (rosters, owners, traded picks, transactions) is cached as raw JSON with short TTLs (15 minutes for rosters and picks, 1 hour for the rest), since it changes during the season.

  When a source is down, the last good copy is served and marked `stale`, and every response carries a `freshness` block (`asOf`, `ageSeconds`, `stale`) so the UI can say how old the data is. After a failure the client cools down for 2 minutes, serving cached data immediately rather than making every request wait through retries. With nothing cached, the API returns a 503 problem response naming the source. `GET /api/data-sources` shows when each daily dataset last refreshed and whether the last attempt failed. All timeouts, TTLs and retry settings live in `application.yml`.
- **Value snapshots:** every FantasyCalc refresh appends a dated row to `value_snapshot` rather than overwriting, and old snapshots are pruned after 7 days. Rising/falling values later only need a longer retention window and a query, not a schema change.
- **Testing against recorded responses:** `scripts/record_fixtures.py` records real Sleeper and FantasyCalc responses (with usernames, team names and IDs replaced by fake ones) into `api/src/test/resources/fixtures`. Tests replay them through WireMock, so they check the real response shapes without network access. The "Record fixtures" GitHub Actions workflow re-records them when a shape changes.

- **Deployment shape (phase 6):** the API runs as one Fargate task, not on App Runner (closed to new customers in April 2026) or Lambda (a Spring Boot app that keeps the player catalog in memory suits a long-running process). Choices made for a low fixed cost, each a deliberate trade-off:
  - *HTTP API + VPC link instead of a load balancer.* An ALB costs about $16/month before any traffic. API Gateway's HTTP API reaches the task's private IP through Cloud Map (SRV records) and a VPC link and costs per request, so the task has no public IP and the API has no idle cost. The price is a 30-second request timeout (requests take under a second) and no load-balancer health checks; ECS restarts the task when its container health check (`/actuator/health/liveness`) fails. At higher traffic or with several tasks, an ALB is the better fit.
  - *A NAT instance instead of NAT gateways.* The task and the Lambda need outbound internet for Sleeper and FantasyCalc. A t4g.nano NAT instance costs about $7.50/month with its IP, against about $33/month for one managed NAT gateway. It's a single point of failure for outbound calls only, and the app already serves cached data with its age when an upstream can't be reached.
  - *One small, single-AZ database.* Postgres only holds caches that can be refetched, so one day of backups and no standby are acceptable.
  - *Same-origin frontend.* CloudFront serves the React build from a private S3 bucket (origin access control) and forwards `/api/*` and the Swagger UI to the HTTP API, so the browser calls `/api` exactly as in development: no CORS and no API URL baked into the build. A CloudFront Function rewrites client-side routes like `/leagues/123` to `index.html` (a custom 404 error page would also rewrite the API's own 404s). Fingerprinted assets are cached for a year; `index.html` is revalidated, and each deploy invalidates the CDN.
- **No secrets in code or config:** RDS generates the database password into Secrets Manager. ECS injects it into the API container at start (`DB_USERNAME`/`DB_PASSWORD` from the secret, never in the task definition), and the Lambda reads the secret with its IAM role. GitHub Actions signs in with OIDC to a role that only this repository's `production` environment can assume. A CDK test fails if any password-like property in the template is a literal.
- **The refresh Lambda reuses the API's code:** a Gradle composite build gives the Lambda the API's providers, stores and Flyway migrations, wired by a small Spring context without the web server (about a second to start, 21 MB zip). There is one implementation of "fetch, validate, store, prune, log" instead of two that could drift. It refreshes the player catalog, the default value formats, and any format a league loaded in the last 30 days. On the API side, `DailyDataset` checks Postgres before calling an upstream whenever its in-memory copy expires, so it picks up the Lambda's copy and page loads don't wait on Sleeper or FantasyCalc. If the Lambda fails, the API still refreshes on demand, as it does locally.
- **Infrastructure tests:** `infra/` has JUnit tests that synthesize the stacks and assert the properties that matter (no public database, credentials only from secrets, the daily schedule and its retries, no public IP on the task, uncached API paths in CloudFront, the OIDC trust scoped to this repository), so a refactor of the CDK code can't quietly open something up. CI also runs `cdk synth` on the real build outputs.

## Known limitations

- Market values lag behind news by up to a day: values refresh daily, and FantasyCalc's own values follow trades, which follow news.
- TE premium and IDP leagues are approximated with the closest standard format, and the UI says so.
- Age curves are applied on top of dynasty market values, which already price in age to some degree, so the projection can overstate how quickly older players decline (and young players rise). The curves are in `projector.yml` so they can be tuned against real outcomes.
- The current-season projection uses roster value, not actual standings, so in-season pick tiers can differ from the real draft order late in the year.
- Taxi and reserve players are treated like any other rostered player, since they can be promoted.
- The projector finds "your" team by Sleeper owner ID, so a co-owner who isn't the roster's primary owner sees the league without a pinned team.
- The frontend's cache lives in memory, so a full page reload refetches (the API's own cache makes that quick).
- Trades are judged with today's pick tiers: a trade doesn't move anyone's projected finish enough to re-tier picks, so the engine keeps them fixed. Picks beyond the third projected season aren't offered.
- In 1QB leagues few teams carry two startable backup QBs, so few are "deep" at QB; QB trades there mostly come from teams with surplus QBs on the bench, within the one-backup rule.
- The history walk reads transaction weeks 1 to 18 of each season. Sleeper's docs don't say which week offseason trades are filed under; if it turns out to be week 0, that's a one-line change in `SleeperLeagueProvider`.
- FantasyCalc's values endpoint is unofficial and undocumented, so it could change without notice. The provider is isolated behind `ValueProvider`, and an empty or malformed response keeps the previous snapshot instead of wiping values.

- The hosted API is one Fargate task: a deploy briefly runs two, but a crash means about a minute of errors while ECS replaces it. The HTTP API is public at its `execute-api` URL as well as through CloudFront; it only serves public Sleeper data and is rate-limited, but a custom domain with the default endpoint disabled would close that path.

## Roadmap

**Build phases**

- [x] 1. Project scaffold: repo layout, Docker Compose, CI, README skeleton
- [x] 2. Sleeper and FantasyCalc providers with caching
- [x] 3. Window projector: lineup optimizer, age curves, pick valuation, labels, API endpoint
- [x] 4. Frontend: league picker and window projector chart
- [x] 5. Trade suggestion engine, API endpoint, and UI
- [x] 6. AWS deployment: Lambda refresh job, infrastructure as code, hosted API and frontend (first deploy needs an AWS account; see [Deploying to AWS](#deploying-to-aws))
- [ ] 7. Stretch: Monte Carlo season simulation, then a trade acceptance-likelihood model

**Later ideas**

- Age curves fitted from historical data: estimate year-over-year fantasy production by age and position from past seasons (a Python notebook in `analytics/`), then write the fitted multipliers into `projector.yml` in place of today's hand-set defaults
- Rising and falling player values from daily snapshots, with buy-low and sell-high signals
- Fuller league-mate profiles: activity and roster-move tendencies beyond the trade signals the engine uses today
- Roster cut and taxi squad advisor
- Position scarcity map across the league
- Trade review: grading past league trades at today's values
- Alerts and a weekly email report

## Credits

Player and pick values come from [FantasyCalc](https://www.fantasycalc.com). League data comes from the public [Sleeper API](https://docs.sleeper.com). This project is not affiliated with either.

## License

[MIT](LICENSE)
