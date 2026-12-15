package com.dynastywindow.infra;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awscdk.App;
import software.amazon.awscdk.StackProps;
import software.amazon.awscdk.assertions.Template;
import software.amazon.awscdk.services.ecs.ContainerImage;

/** Synthesizes the stacks with placeholder build outputs, so tests don't need the Lambda zip or the web build. */
final class StackFixture {

    private StackFixture() {}

    static DeploySettings settings(Path tmp, String alertEmail, String existingOidcArn) {
        try {
            Path zip = Files.writeString(tmp.resolve("refresh-lambda.zip"), "placeholder");
            Path dist = Files.createDirectories(tmp.resolve("dist"));
            Files.writeString(dist.resolve("index.html"), "<!doctype html>");
            return new DeploySettings(1, alertEmail, false, "aalexfongg/dynasty-window", existingOidcArn,
                    tmp, zip, dist);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An app with cdk.json's context (feature flags included), so tests see what {@code cdk synth} produces. */
    @SuppressWarnings("unchecked")
    static App newApp() {
        try {
            Map<String, Object> cdkJson = new ObjectMapper().readValue(Path.of("cdk.json").toFile(), Map.class);
            return App.Builder.create().context((Map<String, Object>) cdkJson.get("context")).build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Template app(DeploySettings settings) {
        App app = newApp();
        DynastyWindowStack stack = new DynastyWindowStack(app, "DynastyWindow", StackProps.builder().build(), settings,
                ContainerImage.fromRegistry("public.ecr.aws/docker/library/eclipse-temurin:21-jre"));
        return Template.fromStack(stack);
    }

    static Template deployRole(DeploySettings settings) {
        App app = newApp();
        return Template.fromStack(new GitHubDeployRoleStack(app, "DeployRole", StackProps.builder().build(), settings));
    }
}
