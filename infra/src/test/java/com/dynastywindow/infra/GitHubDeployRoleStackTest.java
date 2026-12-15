package com.dynastywindow.infra;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awscdk.assertions.Match;
import software.amazon.awscdk.assertions.Template;

class GitHubDeployRoleStackTest {

    @Test
    void trustsOnlyThisRepositorysProductionEnvironment(@TempDir Path tmp) {
        Template template = StackFixture.deployRole(StackFixture.settings(tmp, "", ""));

        template.resourceCountIs("AWS::IAM::OIDCProvider", 1);
        template.hasResourceProperties("AWS::IAM::Role", Match.objectLike(Map.of(
                "AssumeRolePolicyDocument", Match.objectLike(Map.of("Statement", List.of(Match.objectLike(Map.of(
                        "Action", "sts:AssumeRoleWithWebIdentity",
                        "Condition", Map.of("StringEquals", Map.of(
                                "token.actions.githubusercontent.com:aud", "sts.amazonaws.com",
                                "token.actions.githubusercontent.com:sub", List.of(
                                        "repo:aalexfongg/dynasty-window:environment:production",
                                        // Immutable-ID subject, the default for repositories created after July 15, 2026.
                                        "repo:aalexfongg@141688105/dynasty-window@1495929255:environment:production")))))))))));
    }

    @Test
    void canOnlyAssumeTheCdkBootstrapRoles(@TempDir Path tmp) {
        Template template = StackFixture.deployRole(StackFixture.settings(tmp, "", ""));

        template.hasResourceProperties("AWS::IAM::Policy", Match.objectLike(Map.of(
                "PolicyDocument", Match.objectLike(Map.of("Statement", List.of(Match.objectLike(Map.of(
                        "Action", List.of("sts:AssumeRole", "sts:TagSession"),
                        "Effect", "Allow",
                        "Resource", Match.objectLike(Map.of("Fn::Join", Match.arrayWith(List.of(
                                Match.arrayWith(List.of(Match.stringLikeRegexp(":role/cdk-hnb659fds-\\*-")))))))))))))));
    }

    @Test
    void reusesAnExistingOidcProvider(@TempDir Path tmp) {
        Template template = StackFixture.deployRole(StackFixture.settings(tmp, "",
                "arn:aws:iam::123456789012:oidc-provider/token.actions.githubusercontent.com"));

        template.resourceCountIs("AWS::IAM::OIDCProvider", 0);
    }
}
