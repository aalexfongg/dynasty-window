# lambda

The daily cache refresh job. An EventBridge rule invokes it at 10:00 UTC. It refreshes Sleeper's `/players/nfl`
catalog and FantasyCalc's dynasty values (the default formats, plus every format a league loaded in the last 30
days) into Postgres, and records each result in `data_refresh`.

It doesn't reimplement anything: a Gradle composite build (`includeBuild("../api")`) pulls in the API's providers,
JDBC stores and Flyway migrations, and a small Spring context (`RefreshJobConfig`, no web server or
auto-configuration) wires them up. The Lambda and the API therefore parse, store, prune and log data the same way,
and whichever starts first on a new database creates the schema.

```bash
./gradlew build      # tests (Testcontainers Postgres + WireMock with the API's recorded fixtures) and the zip
./gradlew lambdaZip  # just build/distributions/refresh-lambda.zip, which the CDK app deploys
```

Configuration (environment variables):

| Variable | Purpose |
|---|---|
| `DB_SECRET_ARN` | On AWS: the RDS-generated Secrets Manager secret (host, port, dbname, username, password) |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Locally, instead of a secret |
| `REFRESH_DEFAULT_FORMATS` | Formats refreshed every day, comma-separated (default `dynasty-qb2-t12-ppr1,dynasty-qb1-t12-ppr1`) |
| `REFRESH_ACTIVE_WINDOW` | Other formats are refreshed if loaded within this window (default `30d`) |

Any `providers.*` setting from the API's `application.yml` can be overridden the same way (for example
`PROVIDERS_HTTP_READ_TIMEOUT=20s`).

If any source fails, the previous copy stays in place (and is served marked stale), the run reports the failure,
and the invocation ends in an error, so EventBridge retries it and the CloudWatch alarm fires.
