package com.dynastywindow.refresh;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.function.Function;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lambda entry point, invoked once a day by an EventBridge rule. The event's content is ignored.
 *
 * <p>Returns the {@link RefreshReport} as JSON. If any source failed, it throws after logging the report, so the
 * invocation counts as an error: EventBridge retries it and the CloudWatch alarm fires.
 */
public class RefreshHandler implements RequestStreamHandler {

    static {
        // Spring Boot would otherwise configure java.util.logging; slf4j-simple already writes to CloudWatch.
        System.setProperty("org.springframework.boot.logging.LoggingSystem", "none");
    }

    private final JsonMapper json = JsonMapper.builder().build();

    @Override
    public void handleRequest(InputStream input, OutputStream output, Context context) {
        RefreshReport report = run(System.getenv(), DatabaseSettings::readSecret);
        json.writeValue(output, report);
        if (!report.succeeded()) {
            throw new RefreshFailedException(report);
        }
    }

    /**
     * Starts the job's Spring context, runs one refresh, and closes it (and its database connection).
     *
     * @param args property overrides in command-line form ({@code --providers.sleeper.base-url=...}), for tests
     */
    public static RefreshReport run(Map<String, String> env, Function<String, String> secretReader, String... args) {
        DatabaseSettings db = DatabaseSettings.fromEnvironment(env, secretReader);
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(RefreshJobConfig.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .initializers(ctx -> ctx.getBeanFactory().registerSingleton("databaseSettings", db))
                .run(args)) {
            return context.getBean(RefreshJob.class).run();
        }
    }

    static final class RefreshFailedException extends RuntimeException {
        RefreshFailedException(RefreshReport report) {
            super("Refresh failed for " + report.failures().stream().map(RefreshReport.Item::source).toList());
        }
    }
}
