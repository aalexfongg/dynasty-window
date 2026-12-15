package com.dynastywindow.provider.sleeper;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dynastywindow.cache.CachedFetcher;
import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.Trade;
import com.dynastywindow.domain.UserAccount;
import com.dynastywindow.provider.NotFoundException;
import com.dynastywindow.provider.UpstreamUnavailableException;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.support.Fixtures;
import com.dynastywindow.support.InMemoryStores;
import com.dynastywindow.support.MutableClock;
import com.dynastywindow.support.TestHttp;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

class SleeperLeagueProviderTest {

    @RegisterExtension
    static WireMockExtension sleeper = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String LEAGUE = "/v1/league/" + Fixtures.LEAGUE_ID;
    private static final Instant START = Instant.parse("2026-12-14T12:00:00Z");

    private final MutableClock clock = new MutableClock(START);
    private final InMemoryStores.Players playerStore = new InMemoryStores.Players();
    private final InMemoryStores.Refreshes refreshLog = new InMemoryStores.Refreshes();
    private SleeperLeagueProvider provider;

    @BeforeEach
    void setUp() {
        String baseUrl = sleeper.baseUrl() + "/v1";
        SleeperProperties props = new SleeperProperties(baseUrl, Duration.ofSeconds(5), Duration.ofHours(24),
                Duration.ofHours(24), Duration.ofHours(1), Duration.ofMinutes(15), Duration.ofDays(7));
        ResilientHttpClient client = new ResilientHttpClient("Sleeper", baseUrl, TestHttp.SETTINGS, clock);
        ResilientHttpClient playersClient = new ResilientHttpClient("Sleeper", baseUrl, TestHttp.SETTINGS.withReadTimeout(Duration.ofSeconds(5)), clock);
        provider = new SleeperLeagueProvider(client, playersClient,
                new CachedFetcher(client, new InMemoryStores.Responses(), clock), playerStore, refreshLog,
                JsonMapper.builder().build(), props, clock);
    }

    private static void stub(String path, String fixture) {
        sleeper.stubFor(get(urlEqualTo(path)).willReturn(okJson(Fixtures.read("sleeper/" + fixture))));
    }

    private static void stubLeague() {
        stub(LEAGUE, "league.json");
        stub(LEAGUE + "/rosters", "league_rosters.json");
        stub(LEAGUE + "/users", "league_users.json");
        stub(LEAGUE + "/traded_picks", "league_traded_picks.json");
        stub(LEAGUE + "/transactions/1", "league_transactions_week1.json");
    }

    @Test
    void looksUpUserCaseInsensitively() {
        stub("/v1/user/manager1", "user.json");

        UserAccount user = provider.user("  Manager1 ");

        assertThat(user.userId()).isEqualTo(Fixtures.USER_ID);
        assertThat(user.displayName()).isEqualTo("manager1");
    }

    @Test
    void unknownUserIsNotFound() {
        // Sleeper answers 200 with a literal null body for usernames that don't exist.
        sleeper.stubFor(get(urlEqualTo("/v1/user/nobody")).willReturn(okJson("null")));

        assertThatThrownBy(() -> provider.user("nobody")).isInstanceOf(NotFoundException.class).hasMessageContaining("nobody");
    }

    @Test
    void unknownLeagueIsNotFound() {
        sleeper.stubFor(get(urlEqualTo("/v1/league/123")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> provider.league("123")).isInstanceOf(NotFoundException.class);
        sleeper.verify(1, getRequestedFor(urlEqualTo("/v1/league/123")));
    }

    @Test
    void listsUserLeaguesForSeason() {
        stub("/v1/user/" + Fixtures.USER_ID + "/leagues/nfl/2026", "user_leagues.json");

        List<League> leagues = provider.leagues(Fixtures.USER_ID, 2026).data();

        assertThat(leagues).singleElement().satisfies(l -> {
            assertThat(l.leagueId()).isEqualTo(Fixtures.LEAGUE_ID);
            assertThat(l.dynasty()).isTrue();
        });
    }

    @Test
    void loadsTeamsPicksAndTrades() {
        stubLeague();

        List<Team> teams = provider.teams(Fixtures.LEAGUE_ID).data();
        List<DraftPick> picks = provider.draftPicks(Fixtures.LEAGUE_ID).data();
        List<Trade> trades = provider.trades(Fixtures.LEAGUE_ID, 1).data();

        assertThat(teams).hasSize(12);
        assertThat(picks).hasSize(108);
        assertThat(trades).hasSize(2);
        // Rosters were fetched once and reused for the pick calculation.
        sleeper.verify(1, getRequestedFor(urlEqualTo(LEAGUE + "/rosters")));
    }

    @Test
    void cachesLeagueDataWithinTtl() {
        stubLeague();

        provider.teams(Fixtures.LEAGUE_ID);
        clock.advance(Duration.ofMinutes(10));
        Cached<List<Team>> cached = provider.teams(Fixtures.LEAGUE_ID);
        sleeper.verify(1, getRequestedFor(urlEqualTo(LEAGUE + "/rosters")));
        assertThat(cached.asOf()).isEqualTo(START);

        clock.advance(Duration.ofMinutes(10));
        provider.teams(Fixtures.LEAGUE_ID);
        sleeper.verify(2, getRequestedFor(urlEqualTo(LEAGUE + "/rosters")));
    }

    @Test
    void servesStaleLeagueDataWhenSleeperIsDown() {
        stubLeague();
        provider.teams(Fixtures.LEAGUE_ID);
        sleeper.stubFor(get(urlEqualTo(LEAGUE + "/rosters")).willReturn(serverError()));
        clock.advance(Duration.ofMinutes(20));

        Cached<List<Team>> result = provider.teams(Fixtures.LEAGUE_ID);

        assertThat(result.stale()).isTrue();
        assertThat(result.asOf()).isEqualTo(START);
        assertThat(result.data()).hasSize(12);
        sleeper.verify(4, getRequestedFor(urlEqualTo(LEAGUE + "/rosters"))); // 1 success + 3 failed attempts
    }

    @Test
    void failsClearlyWhenSleeperIsDownAndNothingIsCached() {
        sleeper.stubFor(get(urlEqualTo(LEAGUE)).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> provider.league(Fixtures.LEAGUE_ID))
                .isInstanceOf(UpstreamUnavailableException.class)
                .hasMessageContaining("Sleeper");
    }

    @Test
    void fetchesPlayerCatalogAtMostOncePerDay() {
        stub("/v1/players/nfl", "players_nfl_subset.json");

        Cached<PlayerCatalog> first = provider.players();
        clock.advance(Duration.ofHours(12));
        provider.players();

        assertThat(first.data().size()).isEqualTo(277);
        assertThat(first.data().find("9221")).get().extracting(p -> p.fullName()).isEqualTo("Jahmyr Gibbs");
        sleeper.verify(1, getRequestedFor(urlEqualTo("/v1/players/nfl")));
        assertThat(refreshLog.get(SleeperLeagueProvider.PLAYERS_SOURCE)).get()
                .extracting(s -> s.lastSuccessAt()).isEqualTo(START);

        clock.advance(Duration.ofHours(13));
        provider.players();
        sleeper.verify(2, getRequestedFor(urlEqualTo("/v1/players/nfl")));
    }

    @Test
    void playerCatalogSurvivesRestartWithoutRefetching() {
        stub("/v1/players/nfl", "players_nfl_subset.json");
        provider.players();
        setUp(); // a new provider instance (fresh memory) over the same stores

        Cached<PlayerCatalog> afterRestart = provider.players();

        assertThat(afterRestart.data().size()).isEqualTo(277);
        sleeper.verify(1, getRequestedFor(urlEqualTo("/v1/players/nfl")));
    }

    @Test
    void servesStalePlayerCatalogWhenRefreshFails() {
        stub("/v1/players/nfl", "players_nfl_subset.json");
        provider.players();
        sleeper.stubFor(get(urlEqualTo("/v1/players/nfl")).willReturn(serverError()));
        clock.advance(Duration.ofHours(25));

        Cached<PlayerCatalog> result = provider.players();

        assertThat(result.stale()).isTrue();
        assertThat(result.age(clock)).isEqualTo(Duration.ofHours(25));
        assertThat(result.data().size()).isEqualTo(277);
    }
}
