package com.dynastywindow.refresh;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Runs the whole job, as the Lambda does, against a real Postgres and recorded upstream responses. */
@Testcontainers
class RefreshJobIntegrationTest {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @RegisterExtension
    static WireMockExtension sleeper = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension fantasyCalc = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private JdbcTemplate db;

    @BeforeEach
    void resetDatabase() {
        db = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
        db.execute("DROP SCHEMA public CASCADE");
        db.execute("CREATE SCHEMA public");
        sleeper.stubFor(get("/players/nfl").willReturn(okJson(fixture("sleeper/players_nfl_subset.json"))));
        fantasyCalc.stubFor(get(urlPathEqualTo("/values/current")).willReturn(okJson(fixture("fantasycalc/values_current.json"))));
    }

    @Test
    void migratesAnEmptyDatabaseAndStoresEveryDataset() {
        RefreshReport report = runJob();

        assertThat(report.succeeded()).isTrue();
        assertThat(report.items()).extracting(RefreshReport.Item::source).containsExactly(
                "sleeper_players", "fantasycalc:dynasty-qb2-t12-ppr1", "fantasycalc:dynasty-qb1-t12-ppr1");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM player", Integer.class)).isPositive();
        assertThat(db.queryForObject("SELECT COUNT(DISTINCT format_key) FROM value_snapshot", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM player_value", Integer.class)).isEqualTo(2 * 397);
        assertThat(db.queryForList("SELECT status FROM data_refresh", String.class)).hasSize(3).containsOnly("SUCCESS");
        fantasyCalc.verify(getRequestedFor(urlPathEqualTo("/values/current"))
                .withQueryParam("numQbs", equalTo("2")).withQueryParam("numTeams", equalTo("12")).withQueryParam("ppr", equalTo("1")));
    }

    @Test
    void alsoRefreshesFormatsLeaguesUseButSkipsOnesNobodyLoadedRecently() {
        runJob();
        Instant now = Instant.now();
        db.update("INSERT INTO value_snapshot (source, format_key, fetched_at) VALUES ('fantasycalc', 'dynasty-qb1-t10-ppr0.5', ?)",
                Timestamp.from(now.minus(2, ChronoUnit.DAYS)));
        db.update("INSERT INTO value_snapshot (source, format_key, fetched_at) VALUES ('fantasycalc', 'dynasty-qb2-t14-ppr0', ?)",
                Timestamp.from(now.minus(60, ChronoUnit.DAYS)));

        RefreshReport report = runJob();

        assertThat(report.items()).extracting(RefreshReport.Item::source)
                .contains("fantasycalc:dynasty-qb1-t10-ppr0.5")
                .doesNotContain("fantasycalc:dynasty-qb2-t14-ppr0");
    }

    @Test
    void reportsAFailedSourceAndKeepsItsPreviousCopy() {
        runJob();
        int playersBefore = db.queryForObject("SELECT COUNT(*) FROM player", Integer.class);
        sleeper.resetAll();
        sleeper.stubFor(get("/players/nfl").willReturn(serverError()));

        RefreshReport report = runJob();

        assertThat(report.succeeded()).isFalse();
        assertThat(report.failures()).singleElement().satisfies(item -> {
            assertThat(item.source()).isEqualTo("sleeper_players");
            assertThat(item.asOf()).isNotNull();
            assertThat(item.error()).contains("kept the copy");
        });
        assertThat(db.queryForObject("SELECT COUNT(*) FROM player", Integer.class)).isEqualTo(playersBefore);
        assertThat(db.queryForObject("SELECT status FROM data_refresh WHERE source = 'sleeper_players'", String.class))
                .isEqualTo("FAILED");
    }

    private RefreshReport runJob() {
        Map<String, String> env = Map.of("DB_URL", postgres.getJdbcUrl(), "DB_USERNAME", postgres.getUsername(),
                "DB_PASSWORD", postgres.getPassword());
        return RefreshHandler.run(env, arn -> {
            throw new AssertionError("no parameter lookup without DB_URL_PARAMETER");
        }, "--providers.sleeper.base-url=" + sleeper.baseUrl(), "--providers.fantasycalc.base-url=" + fantasyCalc.baseUrl(),
                "--providers.http.initial-backoff=10ms", "--providers.http.failure-cooldown=0s");
    }

    private static String fixture(String path) {
        try (InputStream in = RefreshJobIntegrationTest.class.getResourceAsStream("/fixtures/" + path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
