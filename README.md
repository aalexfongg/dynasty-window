# Dynasty Window

[![CI](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml/badge.svg)](https://github.com/aalexfongg/dynasty-window/actions/workflows/ci.yml)

A dynasty fantasy football tool for Sleeper leagues. Enter your Sleeper username, pick a dynasty league, and get:

1. **Window projector:** every team's projected strength this season and the next two, with a league rank and a label (Contender, Fringe, Retool, Rebuild).
2. **Trade suggestions:** realistic trades with specific league-mates that help both sides, valued with [FantasyCalc](https://www.fantasycalc.com) market values.
3. **Trade assistant (optional):** a chat where you ask things like "who should I trade Rhamondre Stevenson to?" and an LLM agent (Claude) calls the projector and trade engine as tools, then explains the answer in plain English. It turns on when an Anthropic API key is set; everything else works without one.

> Status: phases 1 to 5 done, plus the trade assistant. See the [roadmap](#roadmap).
> Status: phase 6 (serverless AWS deployment as code: CDK app, Lambda handlers, deploy workflow). See the [roadmap](#roadmap).

| League picker | Window projector (phone) | Team detail |
|---|---|---|
| ![League picker](docs/screenshots/picker-desktop.png) | ![Window projector on a phone](docs/screenshots/projector-phone.png) | ![Team lineup sheet](docs/screenshots/team-sheet-phone.png) |

![Window projector on desktop](docs/screenshots/projector-desktop.png)

| Trade ideas | A trade card on a phone |
|---|---|
| ![Trade ideas on desktop](docs/screenshots/trades-desktop.png) | ![Trade card with details on a phone](docs/screenshots/trade-card-phone.png) |

| Trade assistant | Trade assistant (phone) |
|---|---|
| ![The trade assistant answering who to trade a player to](docs/screenshots/assistant-desktop.png) | ![The trade assistant on a phone](docs/screenshots/assistant-phone.png) |

_Screenshots use the recorded fixture league (fake team and manager names); the assistant's answer in them is a canned response built from that league's real trade ideas. Regenerate with `cd web && npm run screenshots`._

## Architecture

```mermaid
flowchart LR
    user([Browser]) --> web[React + Vite frontend]
    web -->|REST /api| api[Spring Boot API<br/>Java 21]
    web -->|SSE /assistant, optional| analytics[FastAPI analytics<br/>Python 3.12<br/>trade assistant agent]
    analytics -->|tools: projection, trades| api
    analytics -->|Messages API, streaming| claude[Claude API]
    api --> db[(PostgreSQL<br/>league + value caches)]
    api -->|LeagueProvider| sleeper[Sleeper API]
    api -->|ValueProvider| fc[FantasyCalc values]
    refresh[Daily refresh Lambda<br/>EventBridge schedule] --> db
    refresh --> sleeper
    refresh --> fc
```

- **api/**: the core. Window projector and trade engine live here so the app works without the analytics service.
- **analytics/**: the trade assistant (an LLM agent whose tools wrap the Java API), and later the Monte Carlo season simulation and trade acceptance model (stretch phases).
- **web/**: league picker, window projector chart and table, trade suggestions.
- **lambda/**: packages the API and the daily cache refresh job as Lambda handlers, reusing the API's code.
- **infra/**: the AWS CDK app (Java) that deploys everything; see [Deploying to AWS](#deploying-to-aws).

## Quickstart

Requirements: Docker with Compose v2.

```bash
cp .env.example .env
docker compose up --build
```

To try the trade assistant, put an Anthropic API key (from the [Claude Console](https://platform.claude.com)) in `.env` as `ANTHROPIC_API_KEY=...` before starting. Without it the assistant button is hidden.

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
| `GET /api/leagues/{leagueId}/trades?rosterId=` | Win-win trade ideas for your roster: both sides, each team's window-weighted gain, fairness with the consolidation premium and waiver credit, plain-English reasons, plus every team's positional depth and manager trade profile |
| `GET /api/data-sources` | When the player catalog and each value format last refreshed |
| `GET /assistant/status` (analytics) | Whether the trade assistant is configured, its model and rate limit |
| `POST /assistant/chat` (analytics) | Ask the assistant about one league; the answer streams back as server-sent events (text, each tool call and result, then usage and cost) |

### Running services without Docker

```bash
# API (needs a Postgres; tests start their own with Testcontainers)
cd api && ./gradlew bootRun
cd api && ./gradlew test

# Analytics
cd analytics && uv sync && uv run uvicorn app.main:app --reload
cd analytics && uv run pytest

# Assistant evals against the real model (costs a few cents per case; needs ANTHROPIC_API_KEY)
cd analytics && uv run python evals/run_evals.py

# Frontend (proxies /api to localhost:8080 and /assistant to localhost:8000)
cd web && npm install && npm run dev
cd web && npm test        # Vitest component and unit tests
cd web && npm run e2e     # Playwright smoke test (builds, then runs picker -> projector on phone and desktop)

# Lambda handlers (API + refresh; tests use Testcontainers)
cd lambda && ./gradlew build

# Infrastructure (no AWS account needed for tests or synth)
cd infra && ./gradlew test
cd infra && npm ci && npx cdk synth --quiet   # after building lambda and web
```

## Deploying to AWS

Everything is defined in a Java CDK app in [`infra/`](infra/), and it's serverless: nothing runs, or bills, between
requests. CI synthesizes it and runs assertion tests on the templates on every push. Nothing is deployed until you
run the "Deploy to AWS" workflow (or `cdk deploy`) yourself.

```mermaid
flowchart LR
    user([Browser]) --> cf[CloudFront]
    cf -->|/*| s3[(S3<br/>React build)]
    cf -->|/api/*, signed| url[Lambda Function URL]
    url --> api[API Lambda<br/>Spring Boot + SnapStart]
    eb[EventBridge<br/>daily 10:00 UTC] --> refresh[Refresh Lambda]
    api --> neon[(Neon Postgres<br/>free plan)]
    refresh --> neon
    api --> ext[Sleeper + FantasyCalc]
    refresh --> ext
    cf -->|/assistant/*, signed, streamed| aurl[Lambda Function URL<br/>response streaming]
    aurl --> assistant[Assistant Lambda<br/>FastAPI + Lambda Web Adapter]
    assistant --> claude[Claude API]
    assistant -->|tools: /api via CloudFront| cf
    ssm[SSM Parameter Store<br/>connection string, API key] -.-> api
    ssm -.-> refresh
    ssm -.-> assistant
```

### What you need

1. **An AWS account.** Everything deploys to `us-west-2` (Oregon), the closest AWS region to California, set by `region` in `infra/cdk.json`. CloudFront serves the frontend from edge locations near each user either way.
2. **A Neon project** on the free plan at [neon.com](https://neon.com), in the same region as your AWS resources
   (AWS US West 2, Oregon), so the API and the database sit next to each other. Copy its connection string from the dashboard (Connect > Connection string). Use the direct
   one, not the `-pooler` one, because Flyway's migration lock needs a session connection.
3. **AWS CLI access as an administrator, once**, for the setup below (IAM Identity Center or a temporary admin user;
   delete any access keys afterwards).
4. **Node.js 22 and Java 21** locally for the one-time steps.

### One-time setup

```bash
# Store the Neon connection string as a SecureString (free standard tier). Paste it exactly as Neon shows it.
aws ssm put-parameter --region us-west-2 --name /dynasty-window/database-url --type SecureString \
  --value 'postgresql://<user>:<password>@<host>/<db>?sslmode=require&channel_binding=require'

cd infra && npm ci
# Creates the CDK staging bucket and deploy roles in your account. Bootstrap and the deploy-role stack below don't
# need anything built; only the DynastyWindow stack does (see "Deploy").
npx cdk bootstrap aws://<ACCOUNT_ID>/us-west-2
# Creates the GitHub OIDC provider and a deploy role that only this repo's production environment can assume.
# (If your account already has a GitHub OIDC provider, add -c existingGithubOidcProviderArn=<its ARN>.)
npx cdk deploy DynastyWindow-GitHubDeployRole

# Optional: turn on the trade assistant. Use a key from https://platform.claude.com (Settings > API keys).
# Without this parameter the site works and the assistant button is hidden.
aws ssm put-parameter --region us-west-2 --name /dynasty-window/anthropic-api-key --type SecureString \
  --value 'sk-ant-...'
```

The Anthropic key goes only in Parameter Store, never in GitHub or `cdk.json`: the assistant Lambda gets the
parameter's name and reads the value with its IAM role at cold start. Adding or changing the key later needs no
redeploy; it's picked up by the next cold start (or right away after
`aws lambda update-function-configuration --function-name <AssistantFunctionName output> --description "new key"`,
which recycles the instances). Set a monthly spend limit in the Claude Console too: the app's own cap
(`assistantDailyBudgetUsd`, $2 a day by default) is kept in memory per Lambda instance, so it resets when an instance
is recycled.

Then in GitHub, under **Settings > Environments**, create an environment named `production` (optionally with
yourself as a required reviewer) and add these environment variables:

| Variable | Value |
|---|---|
| `AWS_DEPLOY_ROLE_ARN` | The `DeployRoleArn` output of the stack above: an IAM role ARN like `arn:aws:iam::<account>:role/DynastyWindow-GitHubDeployRole-DeployRole...`, not the stack's own `arn:aws:cloudformation:...` ARN. To print it again: `aws cloudformation describe-stacks --region us-west-2 --stack-name DynastyWindow-GitHubDeployRole --query "Stacks[0].Outputs[?OutputKey=='DeployRoleArn'].OutputValue" --output text` |
| `AWS_REGION` | `us-west-2` (must match `region` in `infra/cdk.json`) |
| `ALERT_EMAIL` | Where the $5 budget alert and refresh failures are emailed (confirm the SNS subscription email AWS sends) |

No AWS keys are stored in GitHub: the workflow exchanges a short-lived GitHub OIDC token for credentials of that
role, and the role can only assume the CDK bootstrap roles. The role trusts both forms of GitHub's subject claim: the classic
`repo:owner/name:environment:production`, and the immutable-ID form (`repo:owner@<ownerId>/name@<repoId>:...`) that
GitHub sends by default for repositories created after July 15, 2026. For a fork, set `githubRepo` and `githubRepoIds`
(from `gh api repos/<owner>/<name> --jq '"\(.owner.id)/\(.id)"'`) in `infra/cdk.json`. No database password is stored anywhere but Parameter
Store.

### Deploy

Run **Actions > Deploy to AWS > Run workflow**. It builds both Lambda zips and the frontend and runs `cdk deploy`. The
first deploy takes about 10 minutes, mostly CloudFront. Publishing the API version takes a minute or two, because
SnapStart starts Spring Boot (and runs the Flyway migrations against Neon) to take its snapshot. The site URL is the
`SiteUrl` output and is in the run's summary, along with whether the assistant is on.

From a laptop instead, from the repository root (needs Java 21 and Node.js 22):

```bash
(cd lambda && ./gradlew lambdaZip)            # lambda/build/distributions/dynasty-window-lambda.zip
analytics/scripts/build-lambda-zip.sh         # analytics/build/dynasty-window-analytics.zip (needs uv)
(cd web && npm ci && npm run build)           # web/dist
cd infra && npx cdk deploy DynastyWindow -c alertEmail=you@example.com
```

Without those builds, the CDK app prints which one is missing and leaves the `DynastyWindow` stack out, so
`cdk deploy DynastyWindow` reports that no stack matches.

To fill the caches right away instead of waiting for 10:00 UTC:
`aws lambda invoke --function-name <RefreshFunctionName output> out.json && cat out.json`.

### Cost

For one league's worth of users (a few thousand requests a month):

| Resource | Monthly |
|---|---|
| API and refresh Lambdas | $0 (always-free: 1M requests and 400,000 GB-seconds a month) |
| CloudFront and S3 | ~$0 to $0.10 (always-free: 1 TB out and 10M requests; the site is about 1 MB) |
| Neon Postgres (free plan: 100 compute-hours, 1 GB storage, scales to zero after 5 minutes) | $0 |
| Assistant Lambda (a few hundred questions a month, mostly waiting on Claude) | $0 (same always-free allowance) |
| SSM Parameter Store (standard), EventBridge schedule, CloudWatch logs and alarm, AWS Budget | $0 |
| **Total (AWS)** | **$0 to $1** |

Claude API usage for the assistant is billed by Anthropic, not AWS, and isn't in the AWS budget: a question costs
a few cents (the chat shows each answer's cost).

A $5 monthly budget (`monthlyBudgetUsd` in `cdk.json`) emails `ALERT_EMAIL` when actual spend passes $4 or the
forecast passes $5. An optional custom domain adds about $12 a year for the name plus $0.50 a month for a Route 53
hosted zone; without one, the app is at its free `*.cloudfront.net` address. CloudFront only accepts certificates from `us-east-1`, so a custom domain's ACM certificate would be the one resource created there (a small separate stack), while everything else stays in `us-west-2`. `npx cdk destroy DynastyWindow`
removes everything except the Parameter Store entry and the Neon project.

## Repository layout

```
api/         Spring Boot 4 REST API (Gradle, Flyway, springdoc-openapi)
analytics/   FastAPI service (uv, pytest, ruff)
web/         React + TypeScript (Vite, TanStack Query, Recharts, Vitest, Playwright, oxlint)
infra/       AWS CDK app in Java (Lambda + SnapStart, CloudFront, S3, EventBridge, budget) with assertion tests
lambda/      Lambda handlers for the API and the daily refresh (Java 21, Gradle composite build on api/)
             (the assistant's Lambda package is built from analytics/ by analytics/scripts/build-lambda-zip.sh)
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
- **Positional strength decides who trades with whom:** for QB, RB, WR and TE, each team's *room* (everyone who starts there this season, FLEX and superflex included, plus half of its two best startable backups) is ranked across the league. A *startable backup* is a bench player worth at least 60% of the league's median last dedicated starter at that position (the median RB2 in a 2-RB league). From the rank, the starters' shortfall against the league median at each slot (your RB2 against the median RB2), and the backups, each group is:
  - **Thin:** starters 10% or more short of the medians *and* a bottom-half room. A buyer.
  - **Strong:** a top-third room with nothing to spare.
  - **Deep:** two or more startable backups, or a top-third room with one. A seller.
  - **Solid:** everything else.

  The first version marked any group with no startable bench backup as thin, which labeled a team with three elite starting WRs and an empty bench "thin at WR". A top room can now never be thin, a missing backup only adds a small need for a bottom-half room, and `DepthAnalyzerTest` pins the elite-WR case as Strong. Candidate pools only offer what a team can spare (players benched now or in its window season, or starters where it is deep) and never at a position where the other team is already deep. Two hard rules follow: a team already deep at a position can't take on more players there than it sends, and no trade can leave a team with fewer than one startable backup at a position (or fewer than it had). Partners are ranked by *complementarity*: your need at each position times their depth there, plus the reverse, so if you're thin at QB and deep at WR/RB, a partner deep at QB and thin at WR/RB scores highest.
- **Redraft values for the current season:** FantasyCalc returns a redraft value (this season only) next to each dynasty value. The current season's projection uses `0.5 x dynasty + 0.5 x redraft` (`projector.redraft-weight`), with redraft values rescaled so both sum to the same total across the league; seasons two and three stay dynasty value x age curve. Dynasty values price in future years, so on their own they understate a productive 29-year-old this season and overstate a stashed rookie or a player out for the year. The blend applies to every team, not only contenders, because ranking a season needs every roster on one scale; contenders feel it most because their window weights put 60% on this season. Trade fairness still uses dynasty values, since that's what a trade costs in the market. The trade-off: redraft values swing with injuries and weekly news, so the current season is noisier than before, and late in the season a player's rest-of-season value is small even if they're a long-term starter.
- **Candidate generation without brute force:** each side's pool is capped at its 8 most valuable spare players and 3 best picks, then 1-for-1, 2-for-1, 1-for-2 and 2-for-2 combinations are formed (throw-ins under 20% of their partner asset are skipped). A cheap value-range check (fairness ≥ 0.80 after the premium) runs before any lineup is re-optimized, and partners are searched in parallel. On the recorded 12-team league this takes about 0.6 s per request. Among a partner's trades, one that only adds a filler to a better-scoring trade is dropped, and the same package is shown to at most two partners.
- **Consolidation premium:** summed values treat 4,000 + 4,000 as equal to 8,000, but managers don't, because roster spots are limited and only one player fills a lineup slot. The side sending the best asset in the deal is credited `premium = maxPremium x min(1, gap / fullPremiumGap) x best`, where `gap` is how far the best asset stands above the best piece coming back. With the defaults (15%, full at a 40% gap) an 8,000 star for two 4,000s earns +1,200, 8,000 for 6,000 + 2,000 earns +750, and an even swap earns nothing. Fairness is the smaller adjusted side over the larger. The worked examples are unit tests (`ConsolidationPremiumTest`).
- **Waiver credit for uneven trades:** in a 2-for-1 or 3-for-1, the team receiving more players has to cut someone, and the team receiving fewer gets an open roster spot it can fill from waivers. Summed values ignore that, so the package with fewer players is credited, for each extra spot, with `min(waiverValue, the throw-in it replaces)`, using the bigger package's least valuable players as the throw-ins. `waiverValue` is the mean market value of the league's 3 best unrostered QBs, RBs, WRs and TEs, so it reflects each league's own waiver wire: small in a deep league, larger in a shallow one (about 1,100 in the recorded 12-team league). Picks don't take a roster spot until they're used, so only players count. The cap means a throw-in can't count against the side that sends it; at worst it's worth nothing because it would be cut. The waiver credit and the consolidation premium stack because they measure different things: the premium is about concentrating value in one starter (it applies to a 2-for-2 too), the waiver credit is only about roster spots. Both can be tuned or turned off in `trades.yml`. Worked examples are in `WaiverAdjustmentTest` and `TradeFairnessTest`.
  - *Why not FantasyCalc's own trade calculator?* It has no public API. FantasyCalc's [terms](https://fantasycalc.com/terms-of-usage) allow programmatic use of `GET /values/current` only, prohibit scraping, and prohibit using their data to replicate their trade calculator. Their calculator applies a similar adjustment with a flat per-spot amount. This one is derived from the league's own free agents instead, so it's our own method and it adapts to roster depth.
- **Trade scoring:** `score = 0.5 x your gain % + 0.3 x min(acceptance, 2) + 0.2 x fairness points + 0.15 x complementarity`, where `acceptance = partner gain % + window fit + trade-history nudge` stands in for how likely they are to say yes, and fairness points run from 0 at the 0.80 floor to 5 at an even trade. Acceptance is capped because once a partner gains comfortably, more of their gain doesn't make the deal better for you; without the cap the top ideas were lopsided gifts. Every suggestion carries reasons, for example "They're rebuilding and thin at RB (RB2 below the league median); Dylan Sampson is spare on your roster."
- **Manager trade profiles:** Sleeper starts a new league ID each season and links it with `previous_league_id`, so the trade service walks that chain (up to 10 seasons), reads every week's transactions, and attributes each trade to the Sleeper *user* who owned the roster that season. A manager's history follows them, and an orphan takeover starts clean. Profiles record only counts and ages at the time of the trade (trade frequency, picks bought vs. sold, positions bought and sold, average age in vs. out), never values: FantasyCalc only knows today's prices, and judging a 2023 trade by 2026 values measures hindsight, not the manager. The profile is a light nudge, capped at ±0.75 acceptance points and requiring at least two trades behind any tendency, and it shows up in reasons such as "They've traded for 4 picks before." Finished seasons never change, so their transactions are cached for 7 days; if any part of the history can't be loaded, the walk stops, suggestions still return, and the UI says the history is partial. A trained acceptance model replaces this nudge in phase 7.
- **The assistant on Lambda, streaming:** the FastAPI service runs unchanged under [Lambda Web Adapter](https://github.com/awslabs/aws-lambda-web-adapter), a layer that starts uvicorn and relays each request to it, so the same app serves `docker compose` and Lambda. Its Function URL uses `RESPONSE_STREAM`, so answers reach the browser as they're written instead of after the whole agent loop. CloudFront signs requests with origin access control, which for POSTs requires the browser to send the body's SHA-256 (`x-amz-content-sha256`); the web client adds it. The assistant's tools call the Java API through the site's own CloudFront URL, which the stack publishes as an SSM parameter (`/dynasty-window/site-url`) because passing it as an environment variable would make a dependency cycle (CloudFront needs the assistant's URL first). Rate limits use the viewer's IP from `X-Forwarded-For`.
- **Caching and resilience:** each upstream gets its own `ResilientHttpClient` with connect and read timeouts, and retries with exponential backoff (300 ms, then 600 ms) for timeouts, connection errors, 429 and 5xx only. A 404 or bad request fails fast. Data is cached in Postgres at two levels:
  - *Daily datasets* (the ~5 MB Sleeper player catalog, and FantasyCalc values per format) are fetched at most once a day, stored in typed tables, and kept in memory. Page loads never call FantasyCalc directly.
  - *League data* (rosters, owners, traded picks, transactions) is cached as raw JSON with short TTLs (15 minutes for rosters and picks, 1 hour for the rest), since it changes during the season.

  When a source is down, the last good copy is served and marked `stale`, and every response carries a `freshness` block (`asOf`, `ageSeconds`, `stale`) so the UI can say how old the data is. After a failure the client cools down for 2 minutes, serving cached data immediately rather than making every request wait through retries. With nothing cached, the API returns a 503 problem response naming the source. `GET /api/data-sources` shows when each daily dataset last refreshed and whether the last attempt failed. All timeouts, TTLs and retry settings live in `application.yml`.
- **Value snapshots:** every FantasyCalc refresh appends a dated row to `value_snapshot` rather than overwriting, and old snapshots are pruned after 7 days. Rising/falling values later only need a longer retention window and a query, not a schema change.
- **Testing against recorded responses:** `scripts/record_fixtures.py` records real Sleeper and FantasyCalc responses (with usernames, team names and IDs replaced by fake ones) into `api/src/test/resources/fixtures`. Tests replay them through WireMock, so they check the real response shapes without network access. The "Record fixtures" GitHub Actions workflow re-records them when a shape changes.

- **Serverless deployment (phase 6):** the first version of this phase ran the API on a Fargate task with RDS, a NAT instance and an HTTP API, about $31/month. For an app used by one league, almost all of that paid for idle capacity, so the deployment is now serverless and costs $0 to $1/month. What that trades away, deliberately:
  - *Cold starts.* After a few idle minutes, the first request waits for a Lambda restore (about a second with SnapStart) and for Neon to wake its compute (under a second, usually), then loads the player catalog from Postgres into memory. Later requests are warm. That's fine for a handful of users who load a page and then click around; a busy app would want provisioned concurrency or a container again.
  - *SnapStart with a database.* Spring Boot starts during Lambda's init phase, and Lambda snapshots the started JVM when a version is published. With `org.crac` on the classpath, Spring closes the Hikari pool before the snapshot and reopens it after a restore, so a restored instance never reuses a dead connection. Flyway also runs during that init, so a deploy migrates Neon before any traffic reaches the new version.
  - *The same Spring Boot app, not a rewrite.* AWS's `serverless-java-container` turns each Function URL event into a servlet request for the unchanged controllers, so local Docker, tests and Lambda run identical code. Tomcat is excluded from the Lambda zip. Gzip moves from Tomcat to CloudFront, which compresses API responses at the edge under a zero-TTL cache policy.
  - *A Function URL instead of API Gateway.* CloudFront signs requests with origin access control, and the URL uses IAM auth, so only this distribution can call the API (no public endpoint to abuse) and there's no per-request API Gateway charge. The cost is no built-in rate limiting; the budget alert is the backstop.
  - *Neon instead of RDS.* A db.t4g.micro RDS instance is about $14/month even when idle; Neon's free plan scales to zero. The app only talks to "a Postgres URL in Parameter Store," so moving to RDS or Aurora later is a new parameter value (plus networking for a private database), not a code change.
  - *Parameter Store instead of Secrets Manager.* A standard SecureString is free; Secrets Manager is $0.40 per secret per month and adds automatic rotation, which only works for databases AWS manages, not a Neon password.
- **Same-origin frontend:** CloudFront serves the React build from a private S3 bucket (origin access control) and forwards `/api/*` and the Swagger UI to the API, so the browser calls `/api` exactly as in development: no CORS and no API URL baked into the build. A CloudFront Function rewrites client-side routes like `/leagues/123` to `index.html` (a custom 404 error page would also rewrite the API's own 404s). Fingerprinted assets are cached for a year; `index.html` is revalidated, and each deploy invalidates the CDN.
- **No secrets in code or config:** the Neon connection string lives only in SSM Parameter Store. Each function gets the parameter's *name*, reads it with its own IAM role at startup, and turns the libpq URL Neon shows into JDBC settings. GitHub Actions signs in with OIDC to a role that only this repository's `production` environment can assume. CDK tests fail if a password-like property is a literal or a connection string appears in the template.
- **One zip, two handlers:** the `lambda/` project builds a single zip with the API (`ApiHandler`) and the daily refresh job (`RefreshHandler`). The refresh job uses the API's own providers, stores and Flyway migrations through a Gradle composite build, wired by a small Spring context without the web server. There is one implementation of "fetch, validate, store, prune, log" instead of two that could drift. It refreshes the player catalog, the default value formats, and any format a league loaded in the last 30 days. On the API side, `DailyDataset` checks Postgres before calling an upstream whenever its in-memory copy expires, so it picks up the job's copy and page loads don't wait on Sleeper or FantasyCalc. If the job fails, the API still refreshes on demand, as it does locally.
- **Infrastructure tests:** `infra/` has JUnit tests that synthesize the stacks and assert the properties that matter: nothing that bills while idle (no VPC, NAT, RDS, containers or load balancer), SnapStart on, a Function URL that only CloudFront may invoke, credentials only by reference, the daily schedule and its retries, uncached but compressed API paths, the $5 budget, and the OIDC trust scoped to this repository. A refactor can't quietly open something up or add a monthly charge. CI also runs `cdk synth` on the real build outputs.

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
- The assistant's rate limit and daily budget are kept in memory per service instance, so with several instances (e.g. Lambda) the limits apply to each one; a shared store (DynamoDB, Redis) would make them exact. The rate limit keys on the client address the service sees, which behind a proxy is the proxy's.
- The assistant only knows what the projector and trade engine know: no injuries, news or weekly matchups, and the same value lag. It can't propose trades the engine didn't find.
- FantasyCalc's values endpoint is unofficial and undocumented, so it could change without notice. The provider is isolated behind `ValueProvider`, and an empty or malformed response keeps the previous snapshot instead of wiping values.

- The hosted API has cold starts after idle periods (see the serverless trade-offs above), and the first request to a restored instance also reloads the player catalog from Postgres. Neon's free plan caps compute at 100 hours a month, far more than the daily refresh and a league's use need.

## Roadmap

**Build phases**

- [x] 1. Project scaffold: repo layout, Docker Compose, CI, README skeleton
- [x] 2. Sleeper and FantasyCalc providers with caching
- [x] 3. Window projector: lineup optimizer, age curves, pick valuation, labels, API endpoint
- [x] 4. Frontend: league picker and window projector chart
- [x] 5. Trade suggestion engine, API endpoint, and UI
- [x] 6. AWS deployment: Lambda refresh job, infrastructure as code, hosted API and frontend (first deploy needs an AWS account; see [Deploying to AWS](#deploying-to-aws))
- [ ] 7. Stretch: Monte Carlo season simulation, then a trade acceptance-likelihood model
- [x] Extra: trade assistant, an LLM agent over the projector and trade engine

**Later ideas**

- Age curves fitted from historical data: estimate year-over-year fantasy production by age and position from past seasons (a Python notebook in `analytics/`), then write the fitted multipliers into `projector.yml` in place of today's hand-set defaults
- Rising and falling player values from daily snapshots, with buy-low and sell-high signals
- Fuller league-mate profiles: activity and roster-move tendencies beyond the trade signals the engine uses today
- Roster cut and taxi squad advisor
- Position scarcity map across the league
- Trade review: grading past league trades at today's values
- Alerts and a weekly email report
- A voice version of the trade assistant: ask by phone or voice in the browser (speech-to-text, the same agent and tools, text-to-speech), with shorter, spoken-style answers
- Assistant tools for the phase 7 models (championship odds, acceptance likelihood), and an eval run in CI on a nightly schedule with a small budget

## Credits

Player and pick values come from [FantasyCalc](https://www.fantasycalc.com). League data comes from the public [Sleeper API](https://docs.sleeper.com). This project is not affiliated with either.

## License

[MIT](LICENSE)
