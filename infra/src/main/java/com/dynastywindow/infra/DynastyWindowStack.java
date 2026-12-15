package com.dynastywindow.infra;

import software.amazon.awscdk.CfnOutput;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.Tags;
import software.amazon.awscdk.services.ecs.ContainerImage;
import software.constructs.Construct;

/**
 * The whole application: network, database, daily refresh job, API and frontend.
 *
 * <pre>
 * Browser -> CloudFront -+-> S3 (React app)
 *                        +-> /api/* -> HTTP API -> VPC link -> Fargate task (Spring Boot) -> RDS Postgres
 * EventBridge (daily) -> Lambda (refresh job) -> Sleeper + FantasyCalc, then RDS Postgres
 * </pre>
 */
public class DynastyWindowStack extends Stack {

    private final Network network;
    private final Database database;
    private final RefreshJob refreshJob;
    private final ApiService api;
    private final Frontend frontend;

    public DynastyWindowStack(Construct scope, String id, StackProps props, DeploySettings settings, ContainerImage apiImage) {
        super(scope, id, props);
        Tags.of(this).add("project", "dynasty-window");

        network = new Network(this, "Network");
        database = new Database(this, "Database", network, settings.databaseDeletionProtection());
        refreshJob = new RefreshJob(this, "Refresh", network, database, settings.lambdaZip(), settings.alertEmail());
        api = new ApiService(this, "Api", network, database, apiImage, settings.apiDesiredCount());
        frontend = new Frontend(this, "Frontend", settings.webDist(), api.domainName());

        CfnOutput.Builder.create(this, "SiteUrl")
                .description("The app")
                .value("https://" + frontend.distribution().getDistributionDomainName())
                .build();
        CfnOutput.Builder.create(this, "ApiEndpoint")
                .description("HTTP API (CloudFront forwards /api/* here)")
                .value(api.httpApi().getApiEndpoint())
                .build();
        CfnOutput.Builder.create(this, "RefreshFunctionName")
                .description("Invoke to refresh caches now: aws lambda invoke --function-name <this> out.json")
                .value(refreshJob.function().getFunctionName())
                .build();
        CfnOutput.Builder.create(this, "ClusterName").value(api.service().getCluster().getClusterName()).build();
        CfnOutput.Builder.create(this, "ServiceName").value(api.service().getServiceName()).build();
        CfnOutput.Builder.create(this, "DatabaseSecretArn")
                .description("Generated database credentials")
                .value(database.secret().getSecretArn())
                .build();
    }

    public Network network() {
        return network;
    }

    public Database database() {
        return database;
    }

    public RefreshJob refreshJob() {
        return refreshJob;
    }

    public ApiService api() {
        return api;
    }

    public Frontend frontend() {
        return frontend;
    }
}
