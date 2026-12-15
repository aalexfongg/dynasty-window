# lambda

Packages the app for AWS Lambda: one zip (`build/distributions/dynasty-window-lambda.zip`) with two handlers.

- **`com.dynastywindow.serverless.ApiHandler`**: the unchanged Spring Boot API, run by AWS's
  [serverless-java-container](https://github.com/aws/serverless-java-container) (3.x, for Spring Boot 4), which
  turns Lambda Function URL events into servlet requests. Tomcat is excluded. Spring starts during Lambda's init
  phase, so SnapStart snapshots a started app; `org.crac` on the classpath makes Spring close and reopen the
  Hikari pool around the snapshot.
- **`com.dynastywindow.refresh.RefreshHandler`**: the daily cache refresh, invoked by EventBridge at 10:00 UTC (2 or 3 AM Pacific). It
  refreshes Sleeper's player catalog and FantasyCalc's dynasty values (the default formats, plus every format a
  league loaded in the last 30 days) and records each result in `data_refresh`. It runs the API's own providers,
  JDBC stores and Flyway migrations in a small Spring context without the web server.

Both come from the API through a Gradle composite build (`includeBuild("../api")`), so there is no second copy of
any logic.

```bash
./gradlew build      # tests (Testcontainers Postgres + WireMock with the API's recorded fixtures) and the zip
./gradlew lambdaZip  # just the zip, which the CDK app deploys
```

Configuration (environment variables):

| Variable | Purpose |
|---|---|
| `DB_URL_PARAMETER` | On AWS: name of the SSM SecureString holding the connection string as Neon shows it (`postgresql://user:password@host/db?sslmode=require`) |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Locally, instead of a parameter |
| `REFRESH_DEFAULT_FORMATS` | Formats refreshed every day, comma-separated (default `dynasty-qb2-t12-ppr1,dynasty-qb1-t12-ppr1`) |
| `REFRESH_ACTIVE_WINDOW` | Other formats are refreshed if loaded within this window (default `30d`) |

Any setting from the API's `application.yml` can be overridden the same way (for example
`PROVIDERS_HTTP_READ_TIMEOUT=20s`).

If a source fails during a refresh, the previous copy stays in place (and is served marked stale), the run reports
the failure, and the invocation ends in an error, so EventBridge retries it and the CloudWatch alarm fires.
