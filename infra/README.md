# infra

The AWS CDK app (Java) that deploys Dynasty Window, serverless. See "Deploying to AWS" in the
[main README](../README.md) for setup steps and costs.

| Construct | What it creates |
|---|---|
| `DatabaseConnection` | A reference to the SSM SecureString holding the Postgres connection string (created by hand), with read grants |
| `ApiFunction` | The Spring Boot API as a Java 21 Lambda with SnapStart, a `live` alias, and an IAM-auth Function URL |
| `RefreshJob` | The refresh Lambda, its daily EventBridge rule, and a failure alarm to an SNS topic |
| `Frontend` | Private S3 bucket and CloudFront with origin access control for both S3 and the Function URL, SPA routing, and an uncached but compressed `/api/*` behavior |
| `CostGuard` | A monthly AWS Budget ($5 by default) with email alerts |

Stacks: `DynastyWindow` (the app) and `DynastyWindow-GitHubDeployRole` (the OIDC role the deploy workflow uses).

```bash
./gradlew test                 # assertion tests on the synthesized templates (no AWS account needed)
npm ci
npx cdk synth --quiet          # needs ../lambda/build/distributions/dynasty-window-lambda.zip and ../web/dist
npx cdk diff DynastyWindow     # against a deployed account
```

Settings live in `cdk.json` under `context` and can be overridden per command with `-c key=value`:
`region` (default `us-west-2`), `databaseUrlParameter`, `alertEmail`, `monthlyBudgetUsd`, `githubRepo`, and `existingGithubOidcProviderArn` (if
the account already has a GitHub OIDC provider).
