# infra

The AWS CDK app (Java) that deploys Dynasty Window. See "Deploying to AWS" in the [main README](../README.md) for
setup steps and costs.

| Construct | What it creates |
|---|---|
| `Network` | Two-AZ VPC with public, app (outbound via a t4g.nano NAT instance) and isolated data subnets |
| `Database` | RDS PostgreSQL 17 on db.t4g.micro, encrypted, private, with a generated Secrets Manager password |
| `RefreshJob` | The Java 21 refresh Lambda, its daily EventBridge rule, and a failure alarm to an SNS topic |
| `ApiService` | ECS Fargate service for the Spring Boot API, Cloud Map discovery, and a throttled HTTP API with a VPC link |
| `Frontend` | Private S3 bucket, CloudFront with origin access control, SPA routing, `/api/*` forwarded to the HTTP API |

Stacks: `DynastyWindow` (the app) and `DynastyWindow-GitHubDeployRole` (the OIDC role the deploy workflow uses).

```bash
./gradlew test                 # assertion tests on the synthesized templates (no AWS account needed)
npm ci
npx cdk synth --quiet          # needs ../lambda/build/distributions/refresh-lambda.zip and ../web/dist
npx cdk diff DynastyWindow     # against a deployed account
```

Settings live in `cdk.json` under `context` and can be overridden per command with `-c key=value`:
`apiDesiredCount` (0 pauses the API), `alertEmail`, `databaseDeletionProtection`, `githubRepo`, and
`existingGithubOidcProviderArn` (if the account already has a GitHub OIDC provider).
