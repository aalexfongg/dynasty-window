package com.dynastywindow.infra;

import java.nio.file.Path;
import software.amazon.awscdk.App;
import software.amazon.awscdk.Environment;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.services.ecr.assets.Platform;
import software.amazon.awscdk.services.ecs.AssetImageProps;
import software.amazon.awscdk.services.ecs.ContainerImage;

/**
 * CDK entry point. Account and region come from the AWS credentials in use (or {@code CDK_DEFAULT_ACCOUNT} and
 * {@code CDK_DEFAULT_REGION}); nothing account-specific is committed.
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
                        .region(System.getenv("CDK_DEFAULT_REGION"))
                        .build())
                .description("Dynasty Window: dynasty fantasy football window projector and trade finder")
                .build();

        // Built from api/Dockerfile and pushed to the bootstrap ECR repository during cdk deploy (not during synth).
        ContainerImage apiImage = ContainerImage.fromAsset(settings.apiDockerContext().toString(),
                AssetImageProps.builder().platform(Platform.LINUX_ARM64).build());
        new DynastyWindowStack(app, "DynastyWindow", props, settings, apiImage);
        new GitHubDeployRoleStack(app, "DynastyWindow-GitHubDeployRole", props, settings);
        app.synth();
    }
}
