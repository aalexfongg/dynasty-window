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
    class Networking {

        @Test
        void usesOneNatInstanceInsteadOfManagedNatGateways() {
            template.resourceCountIs("AWS::EC2::NatGateway", 0);
            template.resourceCountIs("AWS::EC2::Instance", 1);
            template.hasResourceProperties("AWS::EC2::Instance", Map.of("InstanceType", "t4g.nano"));
        }

        @Test
        void hasNoLoadBalancer() {
            template.resourceCountIs("AWS::ElasticLoadBalancingV2::LoadBalancer", 0);
        }
    }

    @Nested
    class DatabaseInstance {

        @Test
        void isSmallPrivateAndEncrypted() {
            template.hasResourceProperties("AWS::RDS::DBInstance", Map.of(
                    "DBInstanceClass", "db.t4g.micro",
                    "Engine", "postgres",
                    "PubliclyAccessible", false,
                    "StorageEncrypted", true,
                    "MultiAZ", false,
                    "AllocatedStorage", "20"));
        }

        @Test
        void getsItsPasswordFromAGeneratedSecret() {
            template.resourceCountIs("AWS::SecretsManager::Secret", 1);
            template.hasResourceProperties("AWS::RDS::DBInstance", Map.of(
                    "MasterUserPassword", Match.objectLike(Map.of("Fn::Join", Match.arrayWith(List.of(
                            Match.arrayWith(List.of(Match.stringLikeRegexp("resolve:secretsmanager:")))))))));
        }

        @Test
        void acceptsConnectionsOnlyFromTheApiAndTheRefreshJob() {
            Map<String, Map<String, Object>> rules = template.findResources("AWS::EC2::SecurityGroupIngress");
            assertThat(rules.values()).extracting(rule -> properties(rule).get("Description"))
                    .contains("Refresh Lambda", "API tasks");
            assertThat(rules.values()).allSatisfy(rule ->
                    assertThat(properties(rule)).containsKey("SourceSecurityGroupId").doesNotContainKey("CidrIp"));
        }
    }

    @Nested
    class Refresh {

        @Test
        void isAJava21LambdaInTheVpcThatReadsCredentialsFromSecretsManager() {
            template.hasResourceProperties("AWS::Lambda::Function", Match.objectLike(Map.of(
                    "Runtime", "java21",
                    "Architectures", List.of("arm64"),
                    "Handler", "com.dynastywindow.refresh.RefreshHandler::handleRequest",
                    "VpcConfig", Match.anyValue(),
                    "Environment", Map.of("Variables", Match.objectLike(Map.of("DB_SECRET_ARN", Match.anyValue()))))));
        }

        @Test
        void runsDailyAndRetriesFailedRuns() {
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
    class Api {

        @Test
        void runsOneGravitonTaskWithoutAPublicIp() {
            template.hasResourceProperties("AWS::ECS::TaskDefinition", Match.objectLike(Map.of(
                    "Cpu", "256",
                    "Memory", "1024",
                    "RuntimePlatform", Map.of("CpuArchitecture", "ARM64", "OperatingSystemFamily", "LINUX"))));
            template.hasResourceProperties("AWS::ECS::Service", Match.objectLike(Map.of(
                    "DesiredCount", 1,
                    "LaunchType", "FARGATE",
                    "NetworkConfiguration", Map.of("AwsvpcConfiguration", Match.objectLike(Map.of("AssignPublicIp", "DISABLED"))))));
        }

        @Test
        void injectsDatabaseCredentialsAsSecretsNotPlainEnvironment() {
            template.hasResourceProperties("AWS::ECS::TaskDefinition", Match.objectLike(Map.of(
                    "ContainerDefinitions", List.of(Match.objectLike(Map.of(
                            "Secrets", Match.arrayWith(List.of(
                                    Match.objectLike(Map.of("Name", "DB_PASSWORD")),
                                    Match.objectLike(Map.of("Name", "DB_USERNAME")))),
                            "Environment", Match.not(Match.arrayWith(List.of(
                                    Match.objectLike(Map.of("Name", "DB_PASSWORD")))))))))));
        }

        @Test
        void isReachedThroughAThrottledHttpApiAndVpcLink() {
            template.hasResourceProperties("AWS::ApiGatewayV2::Integration", Match.objectLike(Map.of(
                    "IntegrationType", "HTTP_PROXY",
                    "ConnectionType", "VPC_LINK")));
            template.hasResourceProperties("AWS::ApiGatewayV2::Stage", Match.objectLike(Map.of(
                    "StageName", "$default",
                    "DefaultRouteSettings", Match.objectLike(Map.of(
                            "ThrottlingRateLimit", 25, "ThrottlingBurstLimit", 50)))));
            template.hasResourceProperties("AWS::ServiceDiscovery::Service", Match.objectLike(Map.of(
                    "DnsConfig", Match.objectLike(Map.of("DnsRecords", List.of(Map.of("TTL", 10, "Type", "SRV")))))));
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
            template.resourceCountIs("AWS::CloudFront::OriginAccessControl", 1);
        }

        @Test
        void forwardsApiPathsUncachedAndServesTheAppForEverythingElse() {
            Map<String, Map<String, Object>> distributions = template.findResources("AWS::CloudFront::Distribution");
            assertThat(distributions).hasSize(1);
            @SuppressWarnings("unchecked")
            Map<String, Object> config = (Map<String, Object>) properties(distributions.values().iterator().next())
                    .get("DistributionConfig");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> behaviors = (List<Map<String, Object>>) config.get("CacheBehaviors");
            assertThat(behaviors).extracting(b -> b.get("PathPattern"))
                    .containsExactlyInAnyOrder("/api/*", "/swagger-ui*", "/v3/api-docs*");
            // Managed CachingDisabled policy.
            assertThat(behaviors).allSatisfy(b ->
                    assertThat(b.get("CachePolicyId")).isEqualTo("4135ea2d-6df8-44a3-9df3-4b5a84be39ad"));
            assertThat(config.get("DefaultRootObject")).isEqualTo("index.html");
        }

        @Test
        void spaRoutingRewritesRoutesButNotFiles() {
            assertThat(Frontend.SPA_ROUTING).contains("'/index.html'").contains("indexOf('.')");
            template.hasResourceProperties("AWS::CloudFront::Function", Match.objectLike(Map.of(
                    "FunctionConfig", Match.objectLike(Map.of("Runtime", "cloudfront-js-2.0")))));
        }
    }

    @Test
    void templateContainsNoPlaintextCredentials() {
        assertNoLiteralPasswords(template.toJSON(), "template");
    }

    /** Every property whose name mentions a password must be a reference (resolve:secretsmanager), never a string. */
    @SuppressWarnings("unchecked")
    private static void assertNoLiteralPasswords(Object node, String path) {
        if (node instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                String name = String.valueOf(key);
                if (name.toLowerCase().contains("password") && !name.toLowerCase().contains("generate")) {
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

    @Test
    void subscribesTheAlertEmailWhenOneIsConfigured(@TempDir Path dir) {
        Template withEmail = StackFixture.app(StackFixture.settings(dir, "me@example.com", ""));
        withEmail.hasResourceProperties("AWS::SNS::Subscription", Map.of(
                "Protocol", "email", "Endpoint", "me@example.com", "TopicArn", Match.anyValue()));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(Map<String, Object> resource) {
        return (Map<String, Object>) resource.get("Properties");
    }
}
