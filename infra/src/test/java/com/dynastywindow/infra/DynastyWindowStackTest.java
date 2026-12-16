package com.dynastywindow.infra;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awscdk.assertions.Match;
import software.amazon.awscdk.assertions.Template;

class DynastyWindowStackTest {

    @TempDir
    static Path tmp;

    static Template template;

    @BeforeAll
    static void synth() {
        template = StackFixture.app(StackFixture.settings(tmp, "", ""));
    }

    @Nested
    class NothingBillsWhileIdle {

        @Test
        void hasNoNetworkDatabaseOrContainerResources() {
            for (String type : List.of("AWS::EC2::VPC", "AWS::EC2::NatGateway", "AWS::EC2::Instance", "AWS::RDS::DBInstance",
                    "AWS::ECS::Service", "AWS::ElasticLoadBalancingV2::LoadBalancer", "AWS::SecretsManager::Secret",
                    "AWS::ApiGatewayV2::Api")) {
                template.resourceCountIs(type, 0);
            }
        }

        @Test
        void functionsRunOutsideAnyVpc() {
            template.allResourcesProperties("AWS::Lambda::Function", Match.objectLike(Map.of("VpcConfig", Match.absent())));
        }
    }

    @Nested
    class Api {

        @Test
        void isAJava21SnapStartFunctionThatReadsTheDatabaseUrlFromParameterStore() {
            template.hasResourceProperties("AWS::Lambda::Function", Match.objectLike(Map.of(
                    "Handler", ApiFunction.HANDLER,
                    "Runtime", "java21",
                    "Architectures", List.of("arm64"),
                    "MemorySize", 2048,
                    "SnapStart", Map.of("ApplyOn", "PublishedVersions"),
                    "Environment", Map.of("Variables", Match.objectLike(Map.of(
                            "DB_URL_PARAMETER", "/dynasty-window/database-url",
                            "SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE", "4"))))));
        }

        @Test
        void isServedFromALiveAliasThroughAnIamProtectedFunctionUrl() {
            template.hasResourceProperties("AWS::Lambda::Alias", Match.objectLike(Map.of("Name", "live")));
            template.hasResourceProperties("AWS::Lambda::Url", Match.objectLike(Map.of(
                    "AuthType", "AWS_IAM",
                    "TargetFunctionArn", Match.anyValue(),
                    "Qualifier", "live")));
            template.hasResourceProperties("AWS::CloudFront::OriginAccessControl", Match.objectLike(Map.of(
                    "OriginAccessControlConfig", Match.objectLike(Map.of("OriginAccessControlOriginType", "lambda")))));
        }

        @Test
        void onlyCloudFrontMayInvokeTheUrl() {
            template.hasResourceProperties("AWS::Lambda::Permission", Match.objectLike(Map.of(
                    "Action", "lambda:InvokeFunctionUrl",
                    "Principal", "cloudfront.amazonaws.com")));
            Map<String, Map<String, Object>> permissions = template.findResources("AWS::Lambda::Permission");
            assertThat(permissions.values()).extracting(p -> properties(p).get("Principal"))
                    .doesNotContain("*");
        }
    }

    @Nested
    class Assistant {

        @Test
        void isAPythonFunctionRunByLambdaWebAdapterInStreamingMode() {
            template.hasResourceProperties("AWS::Lambda::Function", Match.objectLike(Map.of(
                    "Handler", AssistantFunction.HANDLER,
                    "Runtime", "python3.12",
                    "Architectures", List.of("arm64"),
                    "Layers", List.of(Match.objectLike(Map.of("Fn::Join", Match.anyValue()))),
                    "Environment", Map.of("Variables", Match.objectLike(Map.of(
                            "AWS_LAMBDA_EXEC_WRAPPER", "/opt/bootstrap",
                            "AWS_LWA_INVOKE_MODE", "response_stream",
                            "AWS_LWA_READINESS_CHECK_PATH", "/health",
                            "ANTHROPIC_API_KEY_PARAMETER", "/dynasty-window/anthropic-api-key",
                            "LEAGUE_API_URL_PARAMETER", AssistantFunction.SITE_URL_PARAMETER))))));
            assertThat(template.toJSON().toString()).contains(":753240598075:layer:LambdaAdapterLayerArm64:");
        }

        @Test
        void streamsThroughAnIamProtectedFunctionUrl() {
            template.hasResourceProperties("AWS::Lambda::Url", Match.objectLike(Map.of(
                    "AuthType", "AWS_IAM",
                    "InvokeMode", "RESPONSE_STREAM")));
        }

        @Test
        void neverPutsTheApiKeyInTheTemplate() {
            Map<String, Map<String, Object>> functions = template.findResources("AWS::Lambda::Function");
            // Only the parameter's name (ANTHROPIC_API_KEY_PARAMETER) is set, never the key variable itself.
            assertThat(functions.toString()).doesNotContain("ANTHROPIC_API_KEY=");
        }

        @Test
        void publishesTheSiteUrlForTheAssistantsToolCalls() {
            template.hasResourceProperties("AWS::SSM::Parameter", Match.objectLike(Map.of(
                    "Name", AssistantFunction.SITE_URL_PARAMETER,
                    "Type", "String",
                    "Value", Match.objectLike(Map.of("Fn::Join", Match.anyValue())))));
        }

        @Test
        void isRoutedUncachedUncompressedAndAcceptsPosts() {
            Map<String, Object> route = behaviors(distributionConfig()).stream()
                    .filter(b -> "/assistant/*".equals(b.get("PathPattern")))
                    .findFirst().orElseThrow();
            assertThat(route.get("Compress")).isEqualTo(false);
            assertThat(String.valueOf(route.get("AllowedMethods"))).contains("POST");
            // AWS's managed CachingDisabled policy.
            assertThat(route.get("CachePolicyId")).isEqualTo("4135ea2d-6df8-44a3-9df3-4b5a84be39ad");
        }
    }

    @Nested
    class Secrets {

        @Test
        void eachFunctionReadsItsParametersFromParameterStore() {
            Map<String, Map<String, Object>> policies = template.findResources("AWS::IAM::Policy",
                    Match.objectLike(Map.of("Properties", Match.objectLike(Map.of("PolicyDocument", Match.objectLike(Map.of(
                            "Statement", Match.arrayWith(List.of(Match.objectLike(Map.of(
                                    "Action", Match.arrayWith(List.of("ssm:GetParameter")))))))))))));
            assertThat(policies).hasSize(3);
            assertThat(template.toJSON().toString()).contains(":parameter/dynasty-window/database-url")
                    .contains(":parameter/dynasty-window/anthropic-api-key");
        }

        @Test
        void templateContainsNoPlaintextCredentials() {
            assertNoLiteralPasswords(template.toJSON(), "template");
            assertThat(template.toJSON().toString()).doesNotContain("postgresql://").doesNotContain("DB_PASSWORD")
                    .doesNotContain("sk-ant-");
        }
    }

    @Nested
    class Refresh {

        @Test
        void runsDailyAndRetriesFailedRuns() {
            template.hasResourceProperties("AWS::Lambda::Function", Match.objectLike(Map.of(
                    "Handler", RefreshJob.HANDLER,
                    "Timeout", 300,
                    "Environment", Map.of("Variables", Match.objectLike(Map.of(
                            "DB_URL_PARAMETER", "/dynasty-window/database-url"))))));
            template.hasResourceProperties("AWS::Events::Rule", Match.objectLike(Map.of(
                    "ScheduleExpression", "cron(0 10 * * ? *)",
                    "Targets", List.of(Match.objectLike(Map.of(
                            "RetryPolicy", Map.of("MaximumRetryAttempts", 2, "MaximumEventAgeInSeconds", 7200)))))));
        }

        @Test
        void alarmsWhenARunFails() {
            template.hasResourceProperties("AWS::CloudWatch::Alarm", Match.objectLike(Map.of(
                    "MetricName", "Errors",
                    "Namespace", "AWS/Lambda",
                    "Threshold", 1)));
            template.resourceCountIs("AWS::SNS::Subscription", 0);
        }
    }

    @Nested
    class Site {

        @Test
        void bucketIsPrivate() {
            template.hasResourceProperties("AWS::S3::Bucket", Match.objectLike(Map.of(
                    "PublicAccessBlockConfiguration", Map.of(
                            "BlockPublicAcls", true, "BlockPublicPolicy", true,
                            "IgnorePublicAcls", true, "RestrictPublicBuckets", true))));
            template.hasResourceProperties("AWS::CloudFront::OriginAccessControl", Match.objectLike(Map.of(
                    "OriginAccessControlConfig", Match.objectLike(Map.of("OriginAccessControlOriginType", "s3")))));
        }

        @Test
        void forwardsApiPathsUncachedButCompressed() {
            Map<String, Object> config = distributionConfig();
            List<Map<String, Object>> behaviors = behaviors(config);
            assertThat(behaviors).extracting(b -> b.get("PathPattern"))
                    .containsExactlyInAnyOrder("/api/*", "/assistant/*", "/swagger-ui*", "/v3/api-docs*");
            assertThat(behaviors).filteredOn(b -> !"/assistant/*".equals(b.get("PathPattern")))
                    .allSatisfy(b -> assertThat(b.get("Compress")).isEqualTo(true));
            assertThat(config.get("DefaultRootObject")).isEqualTo("index.html");

            template.hasResourceProperties("AWS::CloudFront::CachePolicy", Match.objectLike(Map.of(
                    "CachePolicyConfig", Match.objectLike(Map.of(
                            "DefaultTTL", 0,
                            "ParametersInCacheKeyAndForwardedToOrigin", Match.objectLike(Map.of(
                                    "EnableAcceptEncodingGzip", true,
                                    "QueryStringsConfig", Map.of("QueryStringBehavior", "all"))))))));
        }

        @Test
        void spaRoutingRewritesRoutesButNotFiles() {
            assertThat(Frontend.SPA_ROUTING).contains("'/index.html'").contains("indexOf('.')");
            template.hasResourceProperties("AWS::CloudFront::Function", Match.objectLike(Map.of(
                    "FunctionConfig", Match.objectLike(Map.of("Runtime", "cloudfront-js-2.0")))));
        }
    }

    @Test
    void deploysToOregonByDefault() {
        DeploySettings defaults = DeploySettings.fromContext(StackFixture.newApp().getNode(), tmp);
        assertThat(defaults.region()).isEqualTo("us-west-2");
    }

    @Test
    void reportsMissingBuildOutputsSoBootstrapCanSkipTheAppStack(@TempDir Path empty) {
        DeploySettings fresh = DeploySettings.fromContext(StackFixture.newApp().getNode(), empty);
        assertThat(fresh.missingBuildOutputs()).hasSize(3);
        assertThat(StackFixture.settings(empty, "", "").missingBuildOutputs()).isEmpty();
    }

    @Nested
    class Budget {

        @Test
        void capsTheMonthAtFiveDollars() {
            template.hasResourceProperties("AWS::Budgets::Budget", Match.objectLike(Map.of(
                    "Budget", Match.objectLike(Map.of(
                            "BudgetType", "COST",
                            "TimeUnit", "MONTHLY",
                            "BudgetLimit", Map.of("Amount", 5, "Unit", "USD"))))));
        }

        @Test
        void emailsActualAndForecastOverrunsWhenAnAddressIsConfigured(@TempDir Path dir) {
            Template withEmail = StackFixture.app(StackFixture.settings(dir, "me@example.com", ""));
            withEmail.hasResourceProperties("AWS::Budgets::Budget", Match.objectLike(Map.of(
                    "NotificationsWithSubscribers", List.of(
                            Match.objectLike(Map.of("Notification", Match.objectLike(Map.of(
                                    "NotificationType", "ACTUAL", "Threshold", 80)))),
                            Match.objectLike(Map.of("Notification", Match.objectLike(Map.of(
                                    "NotificationType", "FORECASTED", "Threshold", 100))))))));
            withEmail.hasResourceProperties("AWS::SNS::Subscription", Map.of(
                    "Protocol", "email", "Endpoint", "me@example.com", "TopicArn", Match.anyValue()));
        }
    }

    /** Every property whose name mentions a password must be a reference, never a string. */
    private static void assertNoLiteralPasswords(Object node, String path) {
        if (node instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                String name = String.valueOf(key);
                if (name.toLowerCase().contains("password")) {
                    assertThat(value).as(path + "." + name).isNotInstanceOf(String.class);
                }
                assertNoLiteralPasswords(value, path + "." + name);
            });
        } else if (node instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                assertNoLiteralPasswords(list.get(i), path + "[" + i + "]");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> distributionConfig() {
        return (Map<String, Object>) properties(
                template.findResources("AWS::CloudFront::Distribution").values().iterator().next()).get("DistributionConfig");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> behaviors(Map<String, Object> config) {
        return (List<Map<String, Object>>) config.get("CacheBehaviors");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(Map<String, Object> resource) {
        return (Map<String, Object>) resource.get("Properties");
    }
}
