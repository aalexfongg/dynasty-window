package com.dynastywindow.projection;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.cache.CachedFetcher;
import com.dynastywindow.domain.LineupSpot;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.SeasonProjection;
import com.dynastywindow.domain.TeamProjection;
import com.dynastywindow.domain.ValuedPick;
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
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * The projector on a real league: recorded Sleeper and FantasyCalc responses (12 teams, 1QB, standard scoring,
 * 2026 season in progress) through the real providers, with the shipped projector.yml. Checks invariants rather than
 * exact numbers, since the hand-checked math lives in {@link WindowProjectorTest}.
 */
class ProjectionServiceFixtureTest {

    @RegisterExtension
    static WireMockExtension upstream = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String LEAGUE = "/v1/league/" + Fixtures.LEAGUE_ID;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-14T12:00:00Z"));
    private ProjectionService service;

    @BeforeEach
    void setUp() throws Exception {
        stub(LEAGUE, "sleeper/league.json");
        stub(LEAGUE + "/rosters", "sleeper/league_rosters.json");
        stub(LEAGUE + "/users", "sleeper/league_users.json");
        stub(LEAGUE + "/traded_picks", "sleeper/league_traded_picks.json");
        stub("/v1/players/nfl", "sleeper/players_nfl_subset.json");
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
        service = new ProjectionService(leagues, values, new WindowProjector(ProjectorPropertiesTest.shipped()), clock);
    }

    private static void stub(String path, String fixture) {
        upstream.stubFor(get(urlEqualTo(path)).willReturn(okJson(Fixtures.read(fixture))));
    }

    @Test
    void projectsEveryTeamForThreeSeasons() {
        ProjectionService.Result result = service.project(Fixtures.LEAGUE_ID);
        Projection p = result.projection();

        assertThat(p.seasons()).containsExactly(2026, 2027, 2028);
        assertThat(p.teams()).hasSize(12);
        assertThat(result.valueSource()).isEqualTo("FantasyCalc");
        assertThat(result.values().stale()).isFalse();

        for (int k = 0; k < 3; k++) {
            int season = k;
            List<Integer> ranks = p.teams().stream().map(t -> t.season(season).rank()).sorted().toList();
            assertThat(ranks).as("ranks in season %d", k).containsExactlyElementsOf(IntStream.rangeClosed(1, 12).boxed().toList());
        }
        // Teams come back in this season's rank order, with strength decreasing.
        assertThat(p.teams()).extracting(t -> t.season(0).rank()).isSorted();
        assertThat(p.teams()).extracting(t -> -t.season(0).strength()).isSorted();
    }

    @Test
    void lineupsUseTheLeaguesStartingSlots() {
        Projection p = service.project(Fixtures.LEAGUE_ID).projection();

        for (TeamProjection team : p.teams()) {
            SeasonProjection now = team.season(0);
            // QB, RB, RB, WR, WR, TE, FLEX, FLEX, K, DEF
            assertThat(now.starters()).extracting(LineupSpot::slot).containsExactly(RosterSlot.QB, RosterSlot.RB,
                    RosterSlot.RB, RosterSlot.WR, RosterSlot.WR, RosterSlot.TE, RosterSlot.FLEX, RosterSlot.FLEX,
                    RosterSlot.K, RosterSlot.DEF);
            assertThat(now.starterValue()).isPositive();
            assertThat(now.strength()).isEqualTo(now.starterValue() + now.benchValue() + now.pickValue());
            // Every starter is worth at least as much as any bench player who could have taken the same slot.
            int worstFlexStarter = now.starters().stream()
                    .filter(s -> s.slot() == RosterSlot.FLEX && s.player() != null)
                    .mapToInt(s -> s.player().projectedValue()).min().orElse(0);
            assertThat(now.bench().stream().filter(b -> RosterSlot.FLEX.accepts(b.position()))
                    .mapToInt(b -> b.projectedValue()).max().orElse(0)).isLessThanOrEqualTo(worstFlexStarter);
        }
    }

    @Test
    void picksAreTieredForNextDraftAndCountFromThen() {
        Projection p = service.project(Fixtures.LEAGUE_ID).projection();

        List<ValuedPick> all2027 = p.teams().stream().flatMap(t -> t.season(1).picks().stream())
                .filter(pick -> pick.season() == 2027).toList();
        assertThat(all2027).isNotEmpty().allSatisfy(pick -> {
            assertThat(pick.tier()).isNotEqualTo(PickTier.UNKNOWN);
            assertThat(pick.value()).isPositive();
        });
        assertThat(p.teams()).allSatisfy(t -> assertThat(t.season(0).picks()).isEmpty());
        // The strongest team's own 2027 1st is Late, the weakest team's is Early.
        TeamProjection best = p.teams().getFirst();
        TeamProjection worst = p.teams().getLast();
        assertThat(tierOfOwnFirst(p, best.rosterId())).isEqualTo(PickTier.LATE);
        assertThat(tierOfOwnFirst(p, worst.rosterId())).isEqualTo(PickTier.EARLY);
    }

    @Test
    void everyTeamHasALabelWithReasons() {
        Projection p = service.project(Fixtures.LEAGUE_ID).projection();

        assertThat(p.teams()).allSatisfy(t -> {
            assertThat(t.window().label()).isNotBlank();
            assertThat(t.window().reasons()).hasSizeGreaterThanOrEqualTo(2);
        });
        assertThat(p.teams().getFirst().window().label()).startsWith("Contender");
        assertThat(p.teams().getLast().window().label()).startsWith("Rebuild");
    }

    private static PickTier tierOfOwnFirst(Projection p, int rosterId) {
        return p.teams().stream()
                .flatMap(t -> t.season(1).picks().stream())
                .filter(pick -> pick.season() == 2027 && pick.round() == 1 && pick.originalRosterId() == rosterId)
                .map(ValuedPick::tier)
                .filter(Objects::nonNull)
                .findFirst().orElseThrow();
    }
}
