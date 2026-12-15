package com.dynastywindow.infra;

import java.nio.file.Path;
import software.amazon.awscdk.App;
import software.amazon.awscdk.Environment;
import software.amazon.awscdk.StackProps;

/**
 * CDK entry point. The account comes from the AWS credentials in use ({@code CDK_DEFAULT_ACCOUNT}), so nothing
 * account-specific is committed; the region is the {@code region} context value (us-west-2 by default).
 */
public final class DynastyWindowApp {

    private DynastyWindowApp() {}

    public static void main(String[] args) {
        App app = new App();
        // cdk.json runs this from infra/, so the repository root is one level up.
        Path repoRoot = Path.of("..").toAbsolutePath().normalize();
        DeploySettings settings = DeploySettings.fromContext(app.getNode(), repoRoot);
        StackProps props = StackProps.builder()
                .env(Environment.builder()
                        .account(System.getenv("CDK_DEFAULT_ACCOUNT"))
                        .region(settings.region())
                        .build())
                .description("Dynasty Window: dynasty fantasy football window projector and trade finder")
                .build();
        new DynastyWindowStack(app, "DynastyWindow", props, settings);
        new GitHubDeployRoleStack(app, "DynastyWindow-GitHubDeployRole", props, settings);
        app.synth();
    }
}
