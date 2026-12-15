package com.dynastywindow.infra;

import java.util.Map;
import java.util.TreeMap;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.services.lambda.Alias;
import software.amazon.awscdk.services.lambda.Architecture;
import software.amazon.awscdk.services.lambda.Code;
import software.amazon.awscdk.services.lambda.Function;
import software.amazon.awscdk.services.lambda.FunctionUrl;
import software.amazon.awscdk.services.lambda.FunctionUrlAuthType;
import software.amazon.awscdk.services.lambda.FunctionUrlOptions;
import software.amazon.awscdk.services.lambda.Runtime;
import software.amazon.awscdk.services.lambda.SnapStartConf;
import software.amazon.awscdk.services.logs.LogGroup;
import software.amazon.awscdk.services.logs.RetentionDays;
import software.constructs.Construct;

/**
 * The Spring Boot API as a Lambda function with SnapStart, behind a Function URL that only CloudFront can call.
 *
 * <p>Lambda bills per request and per millisecond, so an app used by one league costs nothing within the
 * always-free allowance (1 million requests and 400,000 GB-seconds a month). The trade-off is a cold start after idle
 * periods: SnapStart restores a snapshot of the already-started JVM (about a second) instead of booting Spring
 * Boot (about ten). SnapStart applies to published versions, so the URL points at a {@code live} alias that each
 * deploy moves to the new version.
 */
public class ApiFunction extends Construct {

    public static final String HANDLER = "com.dynastywindow.serverless.ApiHandler::handleRequest";

    private final Function function;
    private final Alias alias;
    private final FunctionUrl url;

    public ApiFunction(Construct scope, String id, DatabaseConnection database, java.nio.file.Path lambdaZip) {
        super(scope, id);
        function = Function.Builder.create(this, "Function")
                .description("Dynasty Window REST API (Spring Boot on Lambda with SnapStart)")
                .runtime(Runtime.JAVA_21)
                .architecture(Architecture.ARM_64)
                .handler(HANDLER)
                .code(Code.fromAsset(lambdaZip.toString()))
                // Memory also buys CPU: 2 GB is enough for the trade finder's parallel partner search.
                .memorySize(2048)
                .timeout(Duration.seconds(30))
                .snapStart(SnapStartConf.ON_PUBLISHED_VERSIONS)
                .environment(new TreeMap<>(Map.of(
                        DatabaseConnection.ENV_VARIABLE, database.parameterName(),
                        // One request at a time per instance; a few connections cover the history walk's parallel reads.
                        "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE", "4",
                        "SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE", "0",
                        "JAVA_TOOL_OPTIONS", "-XX:+TieredCompilation -XX:TieredStopAtLevel=1")))
                .logGroup(LogGroup.Builder.create(this, "Logs")
                        .retention(RetentionDays.TWO_WEEKS)
                        .removalPolicy(RemovalPolicy.DESTROY)
                        .build())
                .build();
        database.grantRead(function);

        alias = Alias.Builder.create(this, "Live")
                .aliasName("live")
                .version(function.getCurrentVersion())
                .build();
        // AWS_IAM: requests must be signed, and CloudFront signs them with origin access control.
        url = alias.addFunctionUrl(FunctionUrlOptions.builder().authType(FunctionUrlAuthType.AWS_IAM).build());
    }

    public Function function() {
        return function;
    }

    public Alias alias() {
        return alias;
    }

    public FunctionUrl url() {
        return url;
    }
}
