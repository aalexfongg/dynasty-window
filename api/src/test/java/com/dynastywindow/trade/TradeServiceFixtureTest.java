package com.dynastywindow.trade;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dynastywindow.cache.CachedFetcher;
import com.dynastywindow.domain.ManagerProfile;
import com.dynastywindow.domain.TradeAsset;
import com.dynastywindow.domain.TradeSuggestion;
import com.dynastywindow.projection.ProjectionService;
import com.dynastywindow.projection.ProjectorPropertiesTest;
import com.dynastywindow.projection.WindowProjector;
import com.dynastywindow.provider.NotFoundException;
import com.dynastywindow.provider.fantasycalc.FantasyCalcProperties;
import com.dynastywindow.provider.fantasycalc.FantasyCalcValueProvider;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.provider.sleeper.SleeperLeagueProvider;
import com.dynastywindow.provider.sleeper.SleeperProperties;
import com.dynastywindow.support.Fixtures;
import com.dynastywindow.support.InMemoryStores;
import com.dynastywindow.support.MutableClock;
import com.dynastywindow.support.TestHttp;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The trade engine on a real league: recorded Sleeper and FantasyCalc responses through the real providers, with the
 * shipped projector.yml and trades.yml. A second, synthetic season (the same rosters, marked complete) sits behind
 * the recorded one so the history walk follows {@code previous_league_id}. Checks the engine's guarantees rather
 * than exact trades, since the hand-checked math lives in {@link TradeFinderTest}.
 */
class TradeServiceFixtureTest {

    @RegisterExtension
    static WireMockExtension upstream = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    static final String PREVIOUS_ID = "1181182612893843456";
    private static final String LEAGUE = "/v1/league/" + Fixtures.LEAGUE_ID;
    private static final String PREVIOUS = "/v1/league/" + PREVIOUS_ID;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-14T12:00:00Z"));
    private TradeService service;

    @BeforeEach
    void setUp() throws Exception {
        JsonMapper json = JsonMapper.builder().build();
        // Week 1 has the recorded trades; every other week is empty.
        upstream.stubFor(get(urlPathMatching("/v1/league/\\d+/transactions/\\d+")).willReturn(okJson("[]")).atPriority(10));
        stub(LEAGUE, Fixtures.read("sleeper/league.json"));
        stub(LEAGUE + "/rosters", Fixtures.read("sleeper/league_rosters.json"));
        stub(LEAGUE + "/users", Fixtures.read("sleeper/league_users.json"));
        stub(LEAGUE + "/traded_picks", Fixtures.read("sleeper/league_traded_picks.json"));
        stub(LEAGUE + "/transactions/1", Fixtures.read("sleeper/league_transactions_week1.json"));
        ObjectNode previous = (ObjectNode) json.readTree(Fixtures.read("sleeper/league.json"));
        previous.put("league_id", PREVIOUS_ID).put("season", "2025").put("status", "complete").putNull("previous_league_id");
        stub(PREVIOUS, json.writeValueAsString(previous));
        stub(PREVIOUS + "/rosters", Fixtures.read("sleeper/league_rosters.json"));
        stub(PREVIOUS + "/users", Fixtures.read("sleeper/league_users.json"));
        stub(PREVIOUS + "/transactions/1", Fixtures.read("sleeper/league_transactions_week1.json"));
        stub("/v1/players/nfl", Fixtures.read("sleeper/players_nfl_subset.json"));
        upstream.stubFor(get(urlPathEqualTo("/values/current")).willReturn(okJson(Fixtures.read("fantasycalc/values_current.json"))));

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
        ProjectionService projections = new ProjectionService(leagues, values, new WindowProjector(ProjectorPropertiesTest.shipped()), clock);
        TradeProperties props = TradePropertiesTest.shipped();
        service = new TradeService(projections, leagues, new TradeHistoryService(leagues, props.profile()), props, clock);
    }

    private static void stub(String path, String body) {
        upstream.stubFor(get(urlEqualTo(path)).willReturn(okJson(body)).atPriority(1));
    }

    @Test
    void everySuggestionIsWinWinAndWithinTheRules() {
        for (int rosterId = 1; rosterId <= 12; rosterId++) {
            TradeService.Result result = service.suggest(Fixtures.LEAGUE_ID, rosterId);
            for (TradeSuggestion s : result.suggestions()) {
                assertThat(s.partnerRosterId()).isNotEqualTo(rosterId);
                assertThat(s.mine().changePct()).as(s.id()).isGreaterThanOrEqualTo(0.25);
                assertThat(s.partner().changePct()).as(s.id()).isGreaterThanOrEqualTo(0.25);
                assertThat(s.mine().after()).isGreaterThan(s.mine().before());
                assertThat(s.partner().after()).isGreaterThan(s.partner().before());
                assertThat(s.fairness().ratio()).isGreaterThanOrEqualTo(0.80);
                assertThat(s.give()).hasSizeBetween(1, 2);
                assertThat(s.get()).hasSizeBetween(1, 2);
                assertThat(s.give().stream().allMatch(TradeAsset::isPick) && s.get().stream().allMatch(TradeAsset::isPick)).isFalse();
                assertThat(s.reasons()).isNotEmpty();
            }
            // At most five per partner, best first.
            assertThat(result.suggestions()).extracting(s -> -s.score()).isSorted();
            result.suggestions().stream().collect(Collectors.groupingBy(TradeSuggestion::partnerRosterId))
                    .values().forEach(list -> assertThat(list).hasSizeLessThanOrEqualTo(5));
        }
    }

    @Test
    void unevenTradesCreditTheSideThatFreesRosterSpots() {
        boolean sawUneven = false;
        for (int rosterId = 1; rosterId <= 12; rosterId++) {
            for (TradeSuggestion s : service.suggest(Fixtures.LEAGUE_ID, rosterId).suggestions()) {
                TradeSuggestion.Fairness f = s.fairness();
                // The recorded league's waiver wire has free agents with market value.
                assertThat(f.waiverValue()).isPositive();
                long givePlayers = s.give().stream().filter(a -> !a.isPick()).count();
                long getPlayers = s.get().stream().filter(a -> !a.isPick()).count();
                if (givePlayers == getPlayers) {
                    assertThat(f.waiverCredit()).as(s.id()).isZero();
                    assertThat(f.spotsFreedBy()).isNull();
                } else {
                    sawUneven = true;
                    assertThat(f.rosterSpots()).isEqualTo((int) Math.abs(givePlayers - getPlayers));
                    // Whoever receives fewer players frees the spots.
                    assertThat(f.spotsFreedBy()).isEqualTo(givePlayers < getPlayers ? "partner" : "you");
                    assertThat(f.waiverCredit()).isBetween(1, f.waiverValue() * f.rosterSpots());
                }
            }
        }
        assertThat(sawUneven).isTrue();
    }

    @Test
    void findsSuggestionsAndDescribesEveryTeam() {
        TradeService.Result result = service.suggest(Fixtures.LEAGUE_ID, 1);

        assertThat(result.suggestions()).isNotEmpty();
        assertThat(result.teams()).hasSize(12).allSatisfy(t -> {
            assertThat(t.depth()).extracting(d -> d.position().name()).containsExactly("QB", "RB", "WR", "TE");
            assertThat(t.windowWeights()).hasSize(3);
        });
        Set<String> ids = new HashSet<>();
        result.suggestions().forEach(s -> assertThat(ids.add(s.id())).isTrue());
    }

    @Test
    void walksPreviousSeasonsForTradeProfiles() {
        TradeService.Result result = service.suggest(Fixtures.LEAGUE_ID, 1);

        assertThat(result.history().seasons()).containsExactly(2026, 2025);
        assertThat(result.history().complete()).isTrue();
        assertThat(result.history().trades()).isEqualTo(4);   // two recorded trades, counted in both seasons
        List<ManagerProfile> traders = result.teams().stream().map(TradeService.TeamOutlook::profile)
                .filter(p -> p != null && p.trades() > 0).toList();
        assertThat(traders).isNotEmpty().allSatisfy(p -> {
            assertThat(p.seasons()).isEqualTo(2);
            assertThat(p.highlights()).isNotEmpty();
        });
    }

    @Test
    void missingHistoryDegradesInsteadOfFailing() {
        upstream.stubFor(get(urlEqualTo(PREVIOUS)).willReturn(notFound()).atPriority(1));

        TradeService.Result result = service.suggest(Fixtures.LEAGUE_ID, 1);

        assertThat(result.history().complete()).isFalse();
        assertThat(result.history().seasons()).containsExactly(2026);
        assertThat(result.suggestions()).isNotEmpty();
    }

    @Test
    void unknownRosterIsNotFound() {
        assertThatThrownBy(() -> service.suggest(Fixtures.LEAGUE_ID, 99)).isInstanceOf(NotFoundException.class);
    }
}
