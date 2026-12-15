package com.dynastywindow.projection;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import com.dynastywindow.cache.CachedFetcher;
import com.dynastywindow.provider.fantasycalc.FantasyCalcProperties;
import com.dynastywindow.provider.fantasycalc.FantasyCalcValueProvider;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.provider.sleeper.SleeperLeagueProvider;
import com.dynastywindow.provider.sleeper.SleeperProperties;
import com.dynastywindow.support.Fixtures;
import com.dynastywindow.support.InMemoryStores;
import com.dynastywindow.support.MutableClock;
import com.dynastywindow.support.TestHttp;
import com.dynastywindow.web.LeagueController;
import com.dynastywindow.trade.TradeHistoryService;
import com.dynastywindow.trade.TradeProperties;
import com.dynastywindow.trade.TradePropertiesTest;
import com.dynastywindow.trade.TradeService;
import com.dynastywindow.web.ProjectionController;
import com.dynastywindow.web.TradeController;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the JSON fixtures the frontend tests use (web/src/test/fixtures) by running the real controllers on the
 * recorded Sleeper and FantasyCalc responses, so the frontend is tested against the API's actual output. Skipped
 * in normal builds. Regenerate after changing a response shape:
 *
 * <pre>WRITE_FRONTEND_FIXTURES=true ./gradlew test --tests '*FrontendFixturesWriter'</pre>
 */
@EnabledIfEnvironmentVariable(named = "WRITE_FRONTEND_FIXTURES", matches = "true")
class FrontendFixturesWriter {

    @RegisterExtension
    static WireMockExtension upstream = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String LEAGUE = "/v1/league/" + Fixtures.LEAGUE_ID;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-14T12:00:00Z"));
    private ProjectionService service;
    private SleeperLeagueProvider leagues;
    private FantasyCalcValueProvider values;

    @BeforeEach
    void setUp() throws Exception {
        stub(LEAGUE, "sleeper/league.json");
        stub("/v1/state/nfl", "sleeper/state_nfl.json");
        stub("/v1/user/" + Fixtures.USERNAME, "sleeper/user.json");
        stub("/v1/user/" + Fixtures.USER_ID + "/leagues/nfl/2026", "sleeper/user_leagues.json");
        stub(LEAGUE + "/rosters", "sleeper/league_rosters.json");
        stub(LEAGUE + "/users", "sleeper/league_users.json");
        stub(LEAGUE + "/traded_picks", "sleeper/league_traded_picks.json");
        stub("/v1/players/nfl", "sleeper/players_nfl_subset.json");
        // Trades: week 1 is recorded, the other weeks are empty. The previous season isn't recorded, so the trade
        // history walk stops after this one (and says so).
        upstream.stubFor(get(urlPathMatching("/v1/league/\\d+/transactions/\\d+")).willReturn(okJson("[]")).atPriority(10));
        upstream.stubFor(get(urlEqualTo(LEAGUE + "/transactions/1"))
                .willReturn(okJson(Fixtures.read("sleeper/league_transactions_week1.json"))).atPriority(1));
        upstream.stubFor(get(urlPathEqualTo("/values/current")).willReturn(okJson(Fixtures.read("fantasycalc/values_current.json"))));

        JsonMapper json = JsonMapper.builder().build();
        String sleeperUrl = upstream.baseUrl() + "/v1";
        ResilientHttpClient sleeperClient = new ResilientHttpClient("Sleeper", sleeperUrl, TestHttp.SETTINGS, clock);
        SleeperLeagueProvider leagues = new SleeperLeagueProvider(sleeperClient, sleeperClient,
                new CachedFetcher(sleeperClient, new InMemoryStores.Responses(), clock), new InMemoryStores.Players(),
                new InMemoryStores.Refreshes(), json,
                new SleeperProperties(sleeperUrl, Duration.ofSeconds(5), Duration.ofHours(24), Duration.ofHours(24),
                        Duration.ofHours(1), Duration.ofMinutes(15), Duration.ofDays(7)),
                clock);
        FantasyCalcValueProvider values = new FantasyCalcValueProvider(
                new ResilientHttpClient("FantasyCalc", upstream.baseUrl(), TestHttp.SETTINGS, clock),
                new InMemoryStores.Snapshots(), new InMemoryStores.Refreshes(), json,
                new FantasyCalcProperties(upstream.baseUrl(), Duration.ofHours(24), Duration.ofDays(7), List.of(10, 12, 14)),
                clock);
        this.leagues = leagues;
        this.values = values;
        service = new ProjectionService(leagues, values, new WindowProjector(ProjectorPropertiesTest.shipped()), clock);
    }

    private static void stub(String path, String fixture) {
        upstream.stubFor(get(urlEqualTo(path)).willReturn(okJson(Fixtures.read(fixture))));
    }

    @Test
    void writeFixtures() throws Exception {
        Path dir = Path.of(System.getenv().getOrDefault("FRONTEND_FIXTURES_DIR", "../web/src/test/fixtures"));
        Files.createDirectories(dir);
        ObjectWriter out = JsonMapper.builder().build().writerWithDefaultPrettyPrinter();
        LeagueController leagueController = new LeagueController(leagues, values, clock);
        ProjectionController projectionController = new ProjectionController(service, clock);
        out.writeValue(dir.resolve("user-leagues.json").toFile(), leagueController.userLeagues(Fixtures.USERNAME, null));
        out.writeValue(dir.resolve("league.json").toFile(), leagueController.league(Fixtures.LEAGUE_ID));
        out.writeValue(dir.resolve("projection.json").toFile(), projectionController.projection(Fixtures.LEAGUE_ID));
        TradeProperties tradeProps = TradePropertiesTest.shipped();
        TradeService trades = new TradeService(service, leagues, new TradeHistoryService(leagues, tradeProps.profile()), tradeProps, clock);
        int myRoster = service.project(Fixtures.LEAGUE_ID).projection().teams().stream()
                .filter(t -> Fixtures.USER_ID.equals(t.ownerId())).findFirst().orElseThrow().rosterId();
        out.writeValue(dir.resolve("trades.json").toFile(),
                new TradeController(trades, tradeProps, clock).trades(Fixtures.LEAGUE_ID, myRoster));
    }
}
