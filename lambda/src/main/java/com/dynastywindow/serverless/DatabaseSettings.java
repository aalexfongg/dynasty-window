package com.dynastywindow.serverless;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.ssm.SsmClient;

/**
 * Where the database is and how to log in, for code running on Lambda.
 *
 * <p>On AWS, {@code DB_URL_PARAMETER} names an SSM Parameter Store SecureString holding the connection string exactly
 * as Neon (or RDS, or any Postgres host) shows it: {@code postgresql://user:password@host/dbname?sslmode=require}.
 * The function reads it with its IAM role at startup, so the password is never in code, CloudFormation or the
 * function's configuration. Locally and in tests, {@code DB_URL}, {@code DB_USERNAME} and {@code DB_PASSWORD} work
 * the same way they do for the API.
 */
public record DatabaseSettings(String url, String username, String password) {

    public static final String PARAMETER_VARIABLE = "DB_URL_PARAMETER";

    public static DatabaseSettings fromEnvironment(Map<String, String> env, Function<String, String> parameterReader) {
        return fromParameter(env, parameterReader).orElseGet(() -> {
            String url = env.get("DB_URL");
            if (url == null || url.isBlank()) {
                throw new IllegalStateException("Set " + PARAMETER_VARIABLE + " (on AWS) or DB_URL, DB_USERNAME and DB_PASSWORD");
            }
            return new DatabaseSettings(url, env.getOrDefault("DB_USERNAME", "dynasty"), env.getOrDefault("DB_PASSWORD", ""));
        });
    }

    /** The settings from the SSM parameter, if {@code DB_URL_PARAMETER} is set. */
    public static Optional<DatabaseSettings> fromParameter(Map<String, String> env, Function<String, String> parameterReader) {
        String name = env.get(PARAMETER_VARIABLE);
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(fromConnectionString(parameterReader.apply(name)));
    }

    /**
     * Converts a libpq-style URL ({@code postgresql://user:password@host:port/db?options}) to JDBC settings. TLS is
     * required unless the URL says otherwise, since the database is reached over the internet.
     */
    static DatabaseSettings fromConnectionString(String connectionString) {
        String trimmed = connectionString.trim();
        if (trimmed.startsWith("jdbc:")) {
            trimmed = trimmed.substring("jdbc:".length());
        }
        URI uri = URI.create(trimmed);
        if (!"postgresql".equals(uri.getScheme()) && !"postgres".equals(uri.getScheme())) {
            throw new IllegalArgumentException("Expected a postgresql:// connection string");
        }
        String[] userInfo = uri.getRawUserInfo() == null ? new String[0] : uri.getRawUserInfo().split(":", 2);
        if (userInfo.length != 2) {
            throw new IllegalArgumentException("The connection string must include a user name and password");
        }

        Map<String, String> options = new LinkedHashMap<>();
        if (uri.getRawQuery() != null) {
            for (String pair : uri.getRawQuery().split("&")) {
                String[] kv = pair.split("=", 2);
                String key = decode(kv[0]);
                // libpq spells it channel_binding; pgjdbc spells it channelBinding.
                options.put("channel_binding".equals(key) ? "channelBinding" : key, kv.length > 1 ? decode(kv[1]) : "");
            }
        }
        options.putIfAbsent("sslmode", "require");
        String query = options.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("&"));
        String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
        String url = "jdbc:postgresql://" + uri.getHost() + port + uri.getRawPath() + "?" + query;
        return new DatabaseSettings(url, decode(userInfo[0]), decode(userInfo[1]));
    }

    /** Reads and decrypts a Parameter Store parameter with the function's IAM role. */
    public static String readParameter(String name) {
        try (SsmClient ssm = SsmClient.builder().httpClient(UrlConnectionHttpClient.create()).build()) {
            return ssm.getParameter(r -> r.name(name).withDecryption(true)).parameter().value();
        }
    }

    /** Hands the settings to Spring Boot, which reads {@code DB_URL} and friends in {@code application.yml}. */
    public void applyAsSystemProperties() {
        System.setProperty("DB_URL", url);
        System.setProperty("DB_USERNAME", username);
        System.setProperty("DB_PASSWORD", password);
    }

    private static String decode(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
        return "DatabaseSettings[url=" + url + ", username=" + username + "]";
    }
}
