package com.dynastywindow.infra;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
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
        // The deploy role needs no build outputs, so cdk bootstrap and its one-time deploy work on a fresh clone.
        new GitHubDeployRoleStack(app, "DynastyWindow-GitHubDeployRole", props, settings);
        List<Path> missing = settings.missingBuildOutputs();
        if (missing.isEmpty()) {
            new DynastyWindowStack(app, "DynastyWindow", props, settings);
        } else {
            System.err.println("""
                    Skipping the DynastyWindow stack: build outputs are missing (%s).
                    To synth or deploy it, build them first, from the repository root:
                      (cd lambda && ./gradlew lambdaZip) && analytics/scripts/build-lambda-zip.sh \\
                        && (cd web && npm ci && npm run build)
                    """.formatted(missing.stream().map(Path::toString).collect(Collectors.joining(", "))));
        }
        app.synth();
    }
}
