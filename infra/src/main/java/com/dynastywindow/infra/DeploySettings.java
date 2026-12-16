package com.dynastywindow.infra;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import software.constructs.Node;

/**
 * Everything that varies between deployments, read from CDK context ({@code cdk.json} or {@code -c key=value}).
 * Nothing here is secret: the database connection string lives in SSM Parameter Store and is only referenced by name.
 *
 * @param region where everything deploys (us-west-2, Oregon, by default: closest to the users and the Neon database).
 *     A future custom domain's ACM certificate is the exception: CloudFront requires it in us-east-1.
 * @param databaseUrlParameter name of the SecureString parameter holding the Postgres connection string
 * @param anthropicApiKeyParameter name of the SecureString parameter holding the Anthropic API key for the trade
 *     assistant. Optional at runtime: until it exists, the assistant stays off and the rest of the app works.
 * @param assistantDailyBudgetUsd the assistant's daily Claude API spending cap (per running instance)
 * @param alertEmail where budget and refresh-failure alerts are emailed; blank for none
 * @param monthlyBudgetUsd the AWS Budget's monthly limit in US dollars
 * @param githubRepo {@code owner/name} of the repository whose deploy workflow may assume the deploy role
 * @param githubRepoIds {@code ownerId/repoId}: GitHub's numeric IDs for the owner and repository. Repositories
 *     created after July 15, 2026 put them in the OIDC subject claim ({@code repo:owner@123/name@456:...}).
 * @param existingGithubOidcProviderArn reuse an account's existing GitHub OIDC provider (an account can only have one)
 * @param lambdaZip the zip built by {@code lambda/} with both handlers
 * @param analyticsZip the analytics service (trade assistant) packaged by {@code analytics/scripts/build-lambda-zip.sh}
 * @param webDist the frontend's production build
 */
public record DeploySettings(
        String region,
        String databaseUrlParameter,
        String anthropicApiKeyParameter,
        String assistantDailyBudgetUsd,
        String alertEmail,
        int monthlyBudgetUsd,
        String githubRepo,
        String githubRepoIds,
        String existingGithubOidcProviderArn,
        Path lambdaZip,
        Path analyticsZip,
        Path webDist) {

    public static DeploySettings fromContext(Node node, Path repoRoot) {
        return new DeploySettings(
                string(node, "region", "us-west-2"),
                string(node, "databaseUrlParameter", "/dynasty-window/database-url"),
                string(node, "anthropicApiKeyParameter", "/dynasty-window/anthropic-api-key"),
                string(node, "assistantDailyBudgetUsd", "2"),
                string(node, "alertEmail", ""),
                Integer.parseInt(string(node, "monthlyBudgetUsd", "5")),
                string(node, "githubRepo", "aalexfongg/dynasty-window"),
                string(node, "githubRepoIds", "141688105/1495929255"),
                string(node, "existingGithubOidcProviderArn", ""),
                repoRoot.resolve("lambda/build/distributions/dynasty-window-lambda.zip"),
                repoRoot.resolve("analytics/build/dynasty-window-analytics.zip"),
                repoRoot.resolve("web/dist"));
    }

    private static String string(Node node, String key, String fallback) {
        Object value = node.tryGetContext(key);
        return value == null ? fallback : value.toString().trim();
    }

    /** The Lambda zips and the web build, if any hasn't been built yet. */
    public List<Path> missingBuildOutputs() {
        return Stream.of(lambdaZip, analyticsZip, webDist.resolve("index.html")).filter(p -> !Files.exists(p)).toList();
    }

    /**
     * The OIDC subject claims GitHub may send for a job in {@code environment}: the classic
     * {@code repo:owner/name:environment:x}, and the immutable-ID form that repositories created after July 15, 2026
     * use by default ({@code repo:owner@ownerId/name@repoId:environment:x}).
     */
    public List<String> githubSubjects(String environment) {
        String[] repo = githubRepo.split("/", 2);
        List<String> subjects = new java.util.ArrayList<>(List.of("repo:" + githubRepo + ":environment:" + environment));
        if (!githubRepoIds.isBlank()) {
            String[] ids = githubRepoIds.split("/", 2);
            subjects.add("repo:%s@%s/%s@%s:environment:%s".formatted(repo[0], ids[0], repo[1], ids[1], environment));
        }
        return subjects;
    }
}
