package com.dynastywindow.serverless;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import java.lang.reflect.Proxy;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends Lambda Function URL events (payload format 2.0, what CloudFront forwards) through the real handler and the
 * real Spring Boot application, backed by Postgres in Docker.
 */
class ApiHandlerTest {

    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
    static ApiHandler handler;

    @BeforeAll
    static void start() {
        postgres.start();
        // What the handler does with the SSM parameter on AWS, done directly.
        new DatabaseSettings(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).applyAsSystemProperties();
        handler = new ApiHandler();
    }

    @Test
    void servesHealthAndMigratesTheDatabaseAtStartup() throws Exception {
        JsonNode response = invoke("/actuator/health", "");

        assertThat(response.get("statusCode").asInt()).isEqualTo(200);
        assertThat(response.get("body").asString()).contains("\"status\":\"UP\"");
    }

    @Test
    void servesApiRoutesAsJson() throws Exception {
        JsonNode response = invoke("/api/data-sources", "");

        assertThat(response.get("statusCode").asInt()).isEqualTo(200);
        assertThat(response.toString()).contains("application/json");
    }

    @Test
    void returnsProblemResponsesForBadRequests() throws Exception {
        JsonNode response = invoke("/api/does-not-exist", "x=1");

        assertThat(response.get("statusCode").asInt()).isEqualTo(404);
    }

    private static JsonNode invoke(String path, String query) throws Exception {
        String event = """
                {"version":"2.0","routeKey":"$default","rawPath":"%s","rawQueryString":"%s",
                 "headers":{"host":"abc.lambda-url.us-east-1.on.aws","accept":"application/json"},
                 "requestContext":{"accountId":"anonymous","apiId":"abc","domainName":"abc.lambda-url.us-east-1.on.aws",
                   "domainPrefix":"abc","http":{"method":"GET","path":"%s","protocol":"HTTP/1.1","sourceIp":"203.0.113.1",
                   "userAgent":"test"},"requestId":"req-1","routeKey":"$default","stage":"$default",
                   "time":"15/Dec/2026:04:00:00 +0000","timeEpoch":1797220800000},
                 "isBase64Encoded":false}
                """.formatted(path, query, path);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        handler.handleRequest(new ByteArrayInputStream(event.getBytes(StandardCharsets.UTF_8)), out, testContext());
        return JsonMapper.builder().build().readTree(out.toString(StandardCharsets.UTF_8));
    }

    /** A Lambda context for tests: a request ID, plenty of time left, and a logger that prints. */
    private static Context testContext() {
        LambdaLogger logger = (LambdaLogger) Proxy.newProxyInstance(ApiHandlerTest.class.getClassLoader(),
                new Class<?>[] {LambdaLogger.class}, (proxy, method, args) -> {
                    if (args != null && args.length > 0) {
                        System.out.println(args[0] instanceof byte[] b ? new String(b, StandardCharsets.UTF_8) : args[0]);
                    }
                    return null;
                });
        return (Context) Proxy.newProxyInstance(ApiHandlerTest.class.getClassLoader(), new Class<?>[] {Context.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLogger" -> logger;
                    case "getAwsRequestId" -> "req-1";
                    case "getRemainingTimeInMillis" -> 30_000;
                    case "getMemoryLimitInMB" -> 2048;
                    case "getFunctionName" -> "api";
                    default -> null;
                });
    }
}
