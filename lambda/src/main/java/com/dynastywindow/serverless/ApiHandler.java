package com.dynastywindow.serverless;

import com.amazonaws.serverless.exceptions.ContainerInitializationException;
import com.amazonaws.serverless.proxy.model.AwsProxyResponse;
import com.amazonaws.serverless.proxy.model.HttpApiV2ProxyRequest;
import com.amazonaws.serverless.proxy.spring.SpringBootLambdaContainerHandler;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.dynastywindow.DynastyWindowApplication;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Lambda entry point for the REST API: the unchanged Spring Boot application, served from a Lambda Function URL.
 *
 * <p>Spring starts in the static initializer, during Lambda's init phase. With SnapStart, that happens once when a
 * version is published: Lambda snapshots the started JVM and restores it on a cold start, so users wait for a
 * restore (about a second) instead of a full Spring Boot startup. Because {@code org.crac} is on the classpath,
 * Spring closes the Hikari pool before the snapshot and reopens it after a restore, so no stale connection is
 * ever reused. Flyway runs during that init too, so a deploy migrates the database before traffic reaches it.
 */
public class ApiHandler implements RequestStreamHandler {

    private static final SpringBootLambdaContainerHandler<HttpApiV2ProxyRequest, AwsProxyResponse> HANDLER;

    static {
        DatabaseSettings.fromParameter(System.getenv(), DatabaseSettings::readParameter)
                .ifPresent(DatabaseSettings::applyAsSystemProperties);
        try {
            HANDLER = SpringBootLambdaContainerHandler.getHttpApiV2ProxyHandler(DynastyWindowApplication.class);
        } catch (ContainerInitializationException e) {
            // Failing init makes Lambda retry it on the next request instead of serving from a broken context.
            throw new IllegalStateException("Could not start the Spring Boot application", e);
        }
    }

    @Override
    public void handleRequest(InputStream input, OutputStream output, Context context) throws IOException {
        HANDLER.proxyStream(input, output, context);
    }
}
