package com.dynastywindow.infra;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import software.amazon.awscdk.Aws;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.services.lambda.Architecture;
import software.amazon.awscdk.services.lambda.Code;
import software.amazon.awscdk.services.lambda.Function;
import software.amazon.awscdk.services.lambda.FunctionUrl;
import software.amazon.awscdk.services.lambda.FunctionUrlAuthType;
import software.amazon.awscdk.services.lambda.FunctionUrlOptions;
import software.amazon.awscdk.services.lambda.InvokeMode;
import software.amazon.awscdk.services.lambda.LayerVersion;
import software.amazon.awscdk.services.lambda.Runtime;
import software.amazon.awscdk.services.logs.LogGroup;
import software.amazon.awscdk.services.logs.RetentionDays;
import software.amazon.awscdk.services.ssm.SecureStringParameterAttributes;
import software.amazon.awscdk.services.ssm.StringParameter;
import software.constructs.Construct;

/**
 * The trade assistant: the Python analytics service (FastAPI) as a Lambda function, streaming its answer back
 * through a Function URL that only CloudFront can call.
 *
 * <p>The service runs unchanged under <a href="https://github.com/awslabs/aws-lambda-web-adapter">Lambda Web
 * Adapter</a>, a layer that starts uvicorn, waits for {@code /health}, and relays each request to it. In
 * {@code response_stream} mode (with the URL's {@code RESPONSE_STREAM} invoke mode) the chat's server-sent events
 * reach the browser as they're produced instead of after the whole answer.
 *
 * <p>Two values arrive by SSM parameter name and are read at cold start ({@code app/lambda_bootstrap.py}):
 * <ul>
 *   <li>The Anthropic API key, a SecureString created by hand. If it doesn't exist the assistant is simply off, so
 *       the stack deploys and works without one.</li>
 *   <li>The site's URL, which the assistant's tools call for projections and trades. It's a parameter, not an
 *       environment variable, because CloudFront needs this function's URL first: passing the distribution's domain
 *       straight in would make a dependency cycle.</li>
 * </ul>
 */
public class AssistantFunction extends Construct {

    public static final String HANDLER = "run.sh";
    public static final String SITE_URL_PARAMETER = "/dynasty-window/site-url";
    /** Lambda Web Adapter's public layer (published by AWS in every commercial region from this account). */
    static final String WEB_ADAPTER_LAYER = "arn:aws:lambda:%s:753240598075:layer:LambdaAdapterLayerArm64:30";

    private final Function function;
    private final FunctionUrl url;

    public AssistantFunction(Construct scope, String id, Path analyticsZip, String apiKeyParameter, String dailyBudgetUsd) {
        super(scope, id);
        Map<String, String> environment = new TreeMap<>(Map.of(
                "AWS_LAMBDA_EXEC_WRAPPER", "/opt/bootstrap",
                "AWS_LWA_INVOKE_MODE", "response_stream",
                "AWS_LWA_PORT", "8000",
                "AWS_LWA_READINESS_CHECK_PATH", "/health",
                "ANTHROPIC_API_KEY_PARAMETER", apiKeyParameter,
                "LEAGUE_API_URL_PARAMETER", SITE_URL_PARAMETER,
                "ASSISTANT_DAILY_BUDGET_USD", dailyBudgetUsd));
        function = Function.Builder.create(this, "Function")
                .description("Dynasty Window trade assistant (FastAPI on Lambda Web Adapter, streaming)")
                .runtime(Runtime.PYTHON_3_12)
                .architecture(Architecture.ARM_64)
                .handler(HANDLER)
                .code(Code.fromAsset(analyticsZip.toString()))
                .layers(List.of(LayerVersion.fromLayerVersionArn(this, "WebAdapter",
                        WEB_ADAPTER_LAYER.formatted(Aws.REGION))))
                // The work is waiting on Claude and the API, so memory mostly buys a faster cold start.
                .memorySize(1024)
                // An answer takes a few model calls and tool calls; the app caps them (ASSISTANT_MAX_MODEL_CALLS).
                .timeout(Duration.minutes(3))
                .environment(environment)
                .logGroup(LogGroup.Builder.create(this, "Logs")
                        .retention(RetentionDays.TWO_WEEKS)
                        .removalPolicy(RemovalPolicy.DESTROY)
                        .build())
                .build();

        StringParameter.fromSecureStringParameterAttributes(this, "ApiKey",
                SecureStringParameterAttributes.builder().parameterName(apiKeyParameter).build()).grantRead(function);
        // Imported by name, so the grant doesn't reference the parameter resource (which depends on CloudFront).
        StringParameter.fromStringParameterName(this, "SiteUrl", SITE_URL_PARAMETER).grantRead(function);

        url = function.addFunctionUrl(FunctionUrlOptions.builder()
                .authType(FunctionUrlAuthType.AWS_IAM)
                .invokeMode(InvokeMode.RESPONSE_STREAM)
                .build());
    }

    public Function function() {
        return function;
    }

    public FunctionUrl url() {
        return url;
    }
}
