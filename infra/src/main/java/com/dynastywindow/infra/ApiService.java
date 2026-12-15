package com.dynastywindow.infra;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.Fn;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.aws_apigatewayv2_integrations.HttpServiceDiscoveryIntegration;
import software.amazon.awscdk.aws_apigatewayv2_integrations.HttpServiceDiscoveryIntegrationProps;
import software.amazon.awscdk.services.apigatewayv2.HttpApi;
import software.amazon.awscdk.services.apigatewayv2.HttpStageOptions;
import software.amazon.awscdk.services.apigatewayv2.ThrottleSettings;
import software.amazon.awscdk.services.apigatewayv2.VpcLink;
import software.amazon.awscdk.services.ec2.Port;
import software.amazon.awscdk.services.ec2.SecurityGroup;
import software.amazon.awscdk.services.ecs.AwsLogDriverProps;
import software.amazon.awscdk.services.ecs.CloudMapOptions;
import software.amazon.awscdk.services.ecs.Cluster;
import software.amazon.awscdk.services.ecs.ContainerDefinition;
import software.amazon.awscdk.services.ecs.ContainerDefinitionOptions;
import software.amazon.awscdk.services.ecs.ContainerImage;
import software.amazon.awscdk.services.ecs.ContainerInsights;
import software.amazon.awscdk.services.ecs.CpuArchitecture;
import software.amazon.awscdk.services.ecs.DeploymentCircuitBreaker;
import software.amazon.awscdk.services.ecs.FargateService;
import software.amazon.awscdk.services.ecs.FargateTaskDefinition;
import software.amazon.awscdk.services.ecs.HealthCheck;
import software.amazon.awscdk.services.ecs.LogDrivers;
import software.amazon.awscdk.services.ecs.OperatingSystemFamily;
import software.amazon.awscdk.services.ecs.PortMapping;
import software.amazon.awscdk.services.ecs.RuntimePlatform;
import software.amazon.awscdk.services.ecs.Secret;
import software.amazon.awscdk.services.logs.LogGroup;
import software.amazon.awscdk.services.logs.RetentionDays;
import software.amazon.awscdk.services.servicediscovery.DnsRecordType;
import software.amazon.awscdk.services.servicediscovery.PrivateDnsNamespace;
import software.constructs.Construct;

/**
 * The Spring Boot API as one ECS Fargate task (Graviton, 0.25 vCPU, 1 GB) in the private app subnets, reached
 * through an API Gateway HTTP API and a VPC link.
 *
 * <p>Why not an Application Load Balancer: an ALB costs about $16/month before traffic, more than the task itself.
 * An HTTP API costs $1 per million requests, and with Cloud Map service discovery it routes to the task's private
 * IP, so the task needs no public IP and the API has no idle cost. ECS replaces the task when its container health
 * check fails. App Runner was the other option the plan named; AWS closed it to new customers in April 2026.
 */
public class ApiService extends Construct {

    public static final int PORT = 8080;

    private final FargateService service;
    private final HttpApi httpApi;

    public ApiService(Construct scope, String id, Network network, Database database, ContainerImage image,
            int desiredCount) {
        super(scope, id);
        Cluster cluster = Cluster.Builder.create(this, "Cluster")
                .vpc(network.vpc())
                .containerInsightsV2(ContainerInsights.DISABLED)
                .build();
        PrivateDnsNamespace namespace = PrivateDnsNamespace.Builder.create(this, "Namespace")
                .name("dynasty.internal")
                .vpc(network.vpc())
                .build();

        FargateTaskDefinition task = FargateTaskDefinition.Builder.create(this, "Task")
                .cpu(256)
                .memoryLimitMiB(1024)
                .runtimePlatform(RuntimePlatform.builder()
                        .cpuArchitecture(CpuArchitecture.ARM64)
                        .operatingSystemFamily(OperatingSystemFamily.LINUX)
                        .build())
                .build();
        ContainerDefinition container = task.addContainer("api", ContainerDefinitionOptions.builder()
                .image(image)
                .portMappings(List.of(PortMapping.builder().containerPort(PORT).build()))
                .environment(new TreeMap<>(Map.of(
                        "DB_URL", database.jdbcUrl(),
                        "JAVA_TOOL_OPTIONS", "-XX:MaxRAMPercentage=75")))
                // Injected by ECS from Secrets Manager when the task starts; never stored in the task definition.
                .secrets(new TreeMap<>(Map.of(
                        "DB_USERNAME", Secret.fromSecretsManager(database.secret(), "username"),
                        "DB_PASSWORD", Secret.fromSecretsManager(database.secret(), "password"))))
                .logging(LogDrivers.awsLogs(AwsLogDriverProps.builder()
                        .streamPrefix("api")
                        .logGroup(LogGroup.Builder.create(this, "Logs")
                                .retention(RetentionDays.TWO_WEEKS)
                                .removalPolicy(RemovalPolicy.DESTROY)
                                .build())
                        .build()))
                .healthCheck(HealthCheck.builder()
                        .command(List.of("CMD-SHELL", "curl -fsS http://localhost:" + PORT + "/actuator/health/liveness || exit 1"))
                        .interval(Duration.seconds(30))
                        .timeout(Duration.seconds(5))
                        .retries(3)
                        .startPeriod(Duration.seconds(90))
                        .build())
                .build());

        service = FargateService.Builder.create(this, "Service")
                .cluster(cluster)
                .taskDefinition(task)
                .desiredCount(desiredCount)
                .vpcSubnets(network.appSubnets())
                .assignPublicIp(false)
                .circuitBreaker(DeploymentCircuitBreaker.builder().enable(true).rollback(true).build())
                .minHealthyPercent(100)
                .maxHealthyPercent(200)
                .cloudMapOptions(CloudMapOptions.builder()
                        .cloudMapNamespace(namespace)
                        .name("api")
                        // HTTP APIs need SRV records (address and port) to route to a Cloud Map service.
                        .dnsRecordType(DnsRecordType.SRV)
                        .container(container)
                        .containerPort(PORT)
                        .dnsTtl(Duration.seconds(10))
                        .build())
                .build();
        database.instance().getConnections().allowDefaultPortFrom(service, "API tasks");

        SecurityGroup linkSecurityGroup = SecurityGroup.Builder.create(this, "VpcLinkSecurityGroup")
                .vpc(network.vpc())
                .description("API Gateway VPC link to the API tasks")
                .build();
        service.getConnections().allowFrom(linkSecurityGroup, Port.tcp(PORT), "API Gateway VPC link");
        VpcLink link = VpcLink.Builder.create(this, "VpcLink")
                .vpc(network.vpc())
                .subnets(network.appSubnets())
                .securityGroups(List.of(linkSecurityGroup))
                .build();

        httpApi = HttpApi.Builder.create(this, "HttpApi")
                .description("Dynasty Window API (CloudFront forwards /api/* here)")
                .defaultIntegration(new HttpServiceDiscoveryIntegration("Api", service.getCloudMapService(),
                        HttpServiceDiscoveryIntegrationProps.builder().vpcLink(link).build()))
                .createDefaultStage(false)
                .build();
        // A rate limit caps what a runaway client or a scraper can cost.
        httpApi.addStage("DefaultStage", HttpStageOptions.builder()
                .stageName("$default")
                .autoDeploy(true)
                .throttle(ThrottleSettings.builder().rateLimit(25).burstLimit(50).build())
                .build());
    }

    public FargateService service() {
        return service;
    }

    public HttpApi httpApi() {
        return httpApi;
    }

    /** {@code abc123.execute-api.us-east-1.amazonaws.com}, for CloudFront's origin. */
    public String domainName() {
        return Fn.select(2, Fn.split("/", httpApi.getApiEndpoint()));
    }
}
