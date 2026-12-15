package com.dynastywindow.refresh;

import java.util.Map;
import java.util.function.Function;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Where the refresh job's database is and how to log in.
 *
 * <p>On AWS, {@code DB_SECRET_ARN} names the Secrets Manager secret that RDS generated for the instance (JSON with
 * {@code host}, {@code port}, {@code dbname}, {@code username} and {@code password}), so no credential is ever in
 * the function's configuration. Locally and in tests, {@code DB_URL}, {@code DB_USERNAME} and {@code DB_PASSWORD}
 * work the same way they do for the API.
 */
public record DatabaseSettings(String url, String username, String password) {

    public static DatabaseSettings fromEnvironment(Map<String, String> env, Function<String, String> secretReader) {
        String secretArn = env.get("DB_SECRET_ARN");
        if (secretArn != null && !secretArn.isBlank()) {
            return fromRdsSecret(secretReader.apply(secretArn));
        }
        String url = env.get("DB_URL");
        if (url == null || url.isBlank()) {
            throw new IllegalStateException("Set DB_SECRET_ARN (on AWS) or DB_URL, DB_USERNAME and DB_PASSWORD");
        }
        return new DatabaseSettings(url, env.getOrDefault("DB_USERNAME", "dynasty"), env.getOrDefault("DB_PASSWORD", ""));
    }

    static DatabaseSettings fromRdsSecret(String secretJson) {
        JsonNode secret = JsonMapper.builder().build().readTree(secretJson);
        // RDS enforces TLS (rds.force_ssl defaults to on for PostgreSQL 15+).
        String url = "jdbc:postgresql://%s:%d/%s?sslmode=require".formatted(
                secret.get("host").asString(), secret.path("port").asInt(5432), secret.path("dbname").asString("dynasty"));
        return new DatabaseSettings(url, secret.get("username").asString(), secret.get("password").asString());
    }

    /** Reads a secret's string value with the function's IAM role. */
    public static String readSecret(String secretArn) {
        try (SecretsManagerClient client = SecretsManagerClient.builder()
                .httpClient(UrlConnectionHttpClient.create())
                .build()) {
            return client.getSecretValue(r -> r.secretId(secretArn)).secretString();
        }
    }

    @Override
    public String toString() {
        return "DatabaseSettings[url=" + url + ", username=" + username + "]";
    }
}
