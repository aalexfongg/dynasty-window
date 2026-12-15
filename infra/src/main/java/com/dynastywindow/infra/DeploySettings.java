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
 * @param alertEmail where budget and refresh-failure alerts are emailed; blank for none
 * @param monthlyBudgetUsd the AWS Budget's monthly limit in US dollars
 * @param githubRepo {@code owner/name} of the repository whose deploy workflow may assume the deploy role
 * @param existingGithubOidcProviderArn reuse an account's existing GitHub OIDC provider (an account can only have one)
 * @param lambdaZip the zip built by {@code lambda/} with both handlers
 * @param webDist the frontend's production build
 */
public record DeploySettings(
        String region,
        String databaseUrlParameter,
        String alertEmail,
        int monthlyBudgetUsd,
        String githubRepo,
        String existingGithubOidcProviderArn,
        Path lambdaZip,
        Path webDist) {

    public static DeploySettings fromContext(Node node, Path repoRoot) {
        return new DeploySettings(
                string(node, "region", "us-west-2"),
                string(node, "databaseUrlParameter", "/dynasty-window/database-url"),
                string(node, "alertEmail", ""),
                Integer.parseInt(string(node, "monthlyBudgetUsd", "5")),
                string(node, "githubRepo", "aalexfongg/dynasty-window"),
                string(node, "existingGithubOidcProviderArn", ""),
                repoRoot.resolve("lambda/build/distributions/dynasty-window-lambda.zip"),
                repoRoot.resolve("web/dist"));
    }

    private static String string(Node node, String key, String fallback) {
        Object value = node.tryGetContext(key);
        return value == null ? fallback : value.toString().trim();
    }

    /** The Lambda zip and the web build, if either hasn't been built yet. */
    public List<Path> missingBuildOutputs() {
        return Stream.of(lambdaZip, webDist.resolve("index.html")).filter(p -> !Files.exists(p)).toList();
    }
}
