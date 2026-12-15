package com.dynastywindow.infra;

import java.util.List;
import java.util.Map;
import software.amazon.awscdk.Aws;
import software.amazon.awscdk.CfnOutput;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.services.iam.Effect;
import software.amazon.awscdk.services.iam.IOidcProvider;
import software.amazon.awscdk.services.iam.OidcProviderNative;
import software.amazon.awscdk.services.iam.PolicyStatement;
import software.amazon.awscdk.services.iam.Role;
import software.amazon.awscdk.services.iam.WebIdentityPrincipal;
import software.constructs.Construct;

/**
 * Lets the GitHub Actions deploy workflow sign in to AWS without stored keys.
 *
 * <p>GitHub issues the workflow a short-lived OIDC token; AWS trades it for credentials of this role only when the
 * token says it comes from this repository's {@code production} environment. The role itself can do one thing:
 * assume the roles that {@code cdk bootstrap} created, which carry the actual deploy permissions. Deploy this stack
 * once by hand ({@code cdk deploy DynastyWindow-GitHubDeployRole}); after that the workflow deploys the app.
 */
public class GitHubDeployRoleStack extends Stack {

    public static final String GITHUB_OIDC_URL = "https://token.actions.githubusercontent.com";
    public static final String ENVIRONMENT = "production";

    private final Role role;

    public GitHubDeployRoleStack(Construct scope, String id, StackProps props, DeploySettings settings) {
        super(scope, id, props);
        IOidcProvider provider = settings.existingGithubOidcProviderArn().isBlank()
                ? OidcProviderNative.Builder.create(this, "GitHubOidc")
                        .url(GITHUB_OIDC_URL)
                        .clientIds(List.of("sts.amazonaws.com"))
                        .build()
                : OidcProviderNative.fromOidcProviderArn(this, "GitHubOidc", settings.existingGithubOidcProviderArn());

        role = Role.Builder.create(this, "DeployRole")
                .description("Assumed by GitHub Actions in " + settings.githubRepo() + " (" + ENVIRONMENT + " environment)")
                .maxSessionDuration(Duration.hours(1))
                .assumedBy(new WebIdentityPrincipal(provider.getOidcProviderArn(), Map.of(
                        "StringEquals", Map.of(
                                "token.actions.githubusercontent.com:aud", "sts.amazonaws.com",
                                "token.actions.githubusercontent.com:sub",
                                "repo:" + settings.githubRepo() + ":environment:" + ENVIRONMENT))))
                .build();
        role.addToPolicy(PolicyStatement.Builder.create()
                .effect(Effect.ALLOW)
                .actions(List.of("sts:AssumeRole", "sts:TagSession"))
                .resources(List.of("arn:" + Aws.PARTITION + ":iam::" + Aws.ACCOUNT_ID + ":role/cdk-hnb659fds-*-"
                        + Aws.ACCOUNT_ID + "-" + Aws.REGION))
                .build());

        CfnOutput.Builder.create(this, "DeployRoleArn")
                .description("Set as the AWS_DEPLOY_ROLE_ARN variable of the GitHub production environment")
                .value(role.getRoleArn())
                .build();
    }

    public Role role() {
        return role;
    }
}
