package com.dynastywindow.infra;

import software.amazon.awscdk.CfnOutput;
import software.amazon.awscdk.Stack;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.Tags;
import software.amazon.awscdk.services.ssm.StringParameter;
import software.constructs.Construct;

/**
 * The whole application, serverless: nothing runs (or bills) between requests.
 *
 * <pre>
 * Browser -> CloudFront -+-> S3 (React app)
 *                        +-> /api/* -> Lambda Function URL -> API Lambda (Spring Boot, SnapStart) -> Neon Postgres
 *                        +-> /assistant/* -> Lambda Function URL (streaming) -> assistant Lambda (FastAPI) -> Claude API,
 *                                            and back through CloudFront to /api for projections and trades
 * EventBridge (daily) -> refresh Lambda -> Sleeper + FantasyCalc, then Neon Postgres
 * SSM Parameter Store: the database connection string and the Anthropic API key (SecureStrings, created by hand),
 *                      and the site URL (written by this stack), read by the functions at startup
 * </pre>
 */
public class DynastyWindowStack extends Stack {

    private final DatabaseConnection database;
    private final RefreshJob refreshJob;
    private final ApiFunction api;
    private final AssistantFunction assistant;
    private final Frontend frontend;

    public DynastyWindowStack(Construct scope, String id, StackProps props, DeploySettings settings) {
        super(scope, id, props);
        Tags.of(this).add("project", "dynasty-window");

        database = new DatabaseConnection(this, "Database", settings.databaseUrlParameter());
        refreshJob = new RefreshJob(this, "Refresh", database, settings.lambdaZip(), settings.alertEmail());
        api = new ApiFunction(this, "Api", database, settings.lambdaZip());
        assistant = new AssistantFunction(this, "Assistant", settings.analyticsZip(), settings.anthropicApiKeyParameter(),
                settings.assistantDailyBudgetUsd());
        frontend = new Frontend(this, "Frontend", settings.webDist(), api.url(), assistant.url());
        String siteUrl = "https://" + frontend.distribution().getDistributionDomainName();
        StringParameter.Builder.create(this, "SiteUrlParameter")
                .parameterName(AssistantFunction.SITE_URL_PARAMETER)
                .description("The app's URL, which the trade assistant calls for projections and trades")
                .stringValue(siteUrl)
                .build();
        new CostGuard(this, "Cost", settings.monthlyBudgetUsd(), settings.alertEmail());

        CfnOutput.Builder.create(this, "SiteUrl")
                .description("The app")
                .value(siteUrl)
                .build();
        CfnOutput.Builder.create(this, "ApiFunctionName").value(api.function().getFunctionName()).build();
        CfnOutput.Builder.create(this, "AssistantFunctionName").value(assistant.function().getFunctionName()).build();
        CfnOutput.Builder.create(this, "RefreshFunctionName")
                .description("Invoke to refresh caches now: aws lambda invoke --function-name <this> out.json")
                .value(refreshJob.function().getFunctionName())
                .build();
    }

    public DatabaseConnection database() {
        return database;
    }

    public RefreshJob refreshJob() {
        return refreshJob;
    }

    public ApiFunction api() {
        return api;
    }

    public AssistantFunction assistant() {
        return assistant;
    }

    public Frontend frontend() {
        return frontend;
    }
}
