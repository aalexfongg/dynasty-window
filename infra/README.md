# infra

The AWS CDK app (Java) that deploys Dynasty Window, serverless. See "Deploying to AWS" in the
[main README](../README.md) for setup steps and costs.

| Construct | What it creates |
|---|---|
| `DatabaseConnection` | A reference to the SSM SecureString holding the Postgres connection string (created by hand), with read grants |
| `ApiFunction` | The Spring Boot API as a Java 21 Lambda with SnapStart, a `live` alias, and an IAM-auth Function URL |
| `RefreshJob` | The refresh Lambda, its daily EventBridge rule, and a failure alarm to an SNS topic |
| `AssistantFunction` | The trade assistant (analytics service) as a Python 3.12 Lambda under Lambda Web Adapter, with a streaming IAM-auth Function URL; reads the Anthropic key from an optional SSM SecureString |
| `Frontend` | Private S3 bucket and CloudFront with origin access control for S3 and both Function URLs, SPA routing, an uncached but compressed `/api/*` behavior, and an uncached, streaming `/assistant/*` behavior |
| `CostGuard` | A monthly AWS Budget ($5 by default) with email alerts |

Stacks: `DynastyWindow` (the app) and `DynastyWindow-GitHubDeployRole` (the OIDC role the deploy workflow uses).

```bash
./gradlew test                 # assertion tests on the synthesized templates (no AWS account needed)
npm ci
npx cdk synth --quiet          # needs the lambda zip, ../analytics/build/dynasty-window-analytics.zip and ../web/dist
npx cdk diff DynastyWindow     # against a deployed account
```

Settings live in `cdk.json` under `context` and can be overridden per command with `-c key=value`:
`region` (default `us-west-2`), `databaseUrlParameter`, `anthropicApiKeyParameter` (default
`/dynasty-window/anthropic-api-key`), `assistantDailyBudgetUsd` (default `2`), `alertEmail`, `monthlyBudgetUsd`, `githubRepo`, and `existingGithubOidcProviderArn` (if
the account already has a GitHub OIDC provider).
