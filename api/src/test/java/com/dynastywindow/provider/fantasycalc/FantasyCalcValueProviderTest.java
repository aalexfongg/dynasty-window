package com.dynastywindow.provider.fantasycalc;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.LeagueStatus;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.ScoringFormat;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.provider.UpstreamUnavailableException;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.support.Fixtures;
import com.dynastywindow.support.InMemoryStores;
import com.dynastywindow.support.MutableClock;
import com.dynastywindow.support.TestHttp;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

class FantasyCalcValueProviderTest {

    @RegisterExtension
    static WireMockExtension fantasyCalc = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String VALUES_PATH = "/values/current";
    private static final ValueFormat ONE_QB_12_TEAM_STANDARD = ValueFormat.exact(1, 12, 0);

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-14T12:00:00Z"));
    private final InMemoryStores.Snapshots snapshots = new InMemoryStores.Snapshots();
    private final InMemoryStores.Refreshes refreshLog = new InMemoryStores.Refreshes();
    private FantasyCalcValueProvider provider;

    @BeforeEach
    void setUp() {
        ResilientHttpClient client = new ResilientHttpClient("FantasyCalc", fantasyCalc.baseUrl(), TestHttp.SETTINGS, clock);
        FantasyCalcProperties props = new FantasyCalcProperties(fantasyCalc.baseUrl(), Duration.ofHours(24),
                Duration.ofDays(7), List.of(10, 12, 14));
        provider = new FantasyCalcValueProvider(client, snapshots, refreshLog, JsonMapper.builder().build(), props, clock);
    }

    private static void stubValues() {
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).willReturn(okJson(Fixtures.read("fantasycalc/values_current.json"))));
    }

    @Test
    void parsesRecordedResponseIntoPlayersAndPicks() {
        stubValues();

        ValueSnapshot snapshot = provider.values(ONE_QB_12_TEAM_STANDARD).data();

        assertThat(snapshot.players()).hasSize(397);
        assertThat(snapshot.picks()).hasSize(24);
        assertThat(snapshot.player("9221")).get().satisfies(gibbs -> {
            assertThat(gibbs.name()).isEqualTo("Jahmyr Gibbs");
            assertThat(gibbs.position()).isEqualTo(Position.RB);
            assertThat(gibbs.value()).isEqualTo(11805);
            assertThat(gibbs.overallRank()).isEqualTo(1);
        });
        assertThat(snapshot.pick(2027, 1, PickTier.EARLY)).get().extracting(p -> p.value()).isEqualTo(5005);
    }

    @Test
    void sendsLeagueFormatAsQueryParameters() {
        stubValues();

        provider.values(ValueFormat.exact(2, 14, 0.5));

        fantasyCalc.verify(getRequestedFor(urlPathEqualTo(VALUES_PATH))
                .withQueryParam("isDynasty", equalTo("true"))
                .withQueryParam("numQbs", equalTo("2"))
                .withQueryParam("numTeams", equalTo("14"))
                .withQueryParam("ppr", equalTo("0.5")));
    }

    @Test
    void fetchesEachFormatAtMostOncePerDay() {
        stubValues();

        provider.values(ONE_QB_12_TEAM_STANDARD);
        clock.advance(Duration.ofHours(23));
        Cached<ValueSnapshot> second = provider.values(ONE_QB_12_TEAM_STANDARD);

        fantasyCalc.verify(1, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
        assertThat(second.stale()).isFalse();
        assertThat(second.asOf()).isEqualTo(Instant.parse("2026-12-14T12:00:00Z"));

        clock.advance(Duration.ofHours(2));
        provider.values(ONE_QB_12_TEAM_STANDARD);
        fantasyCalc.verify(2, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
        assertThat(snapshots.snapshots).hasSize(2);
    }

    @Test
    void picksUpSnapshotStoredByTheRefreshJob() {
        stubValues();
        provider.values(ONE_QB_12_TEAM_STANDARD);

        // The daily refresh Lambda runs its own provider against the same database.
        clock.advance(Duration.ofHours(20));
        ResilientHttpClient jobClient = new ResilientHttpClient("FantasyCalc", fantasyCalc.baseUrl(), TestHttp.SETTINGS, clock);
        FantasyCalcProperties props = new FantasyCalcProperties(fantasyCalc.baseUrl(), Duration.ofHours(24),
                Duration.ofDays(7), List.of(10, 12, 14));
        new FantasyCalcValueProvider(jobClient, snapshots, refreshLog, JsonMapper.builder().build(), props, clock)
                .refresh(ONE_QB_12_TEAM_STANDARD);

        // When the API's in-memory copy expires, it reads the job's copy instead of calling FantasyCalc.
        clock.advance(Duration.ofHours(5));
        Cached<ValueSnapshot> result = provider.values(ONE_QB_12_TEAM_STANDARD);

        assertThat(result.stale()).isFalse();
        assertThat(result.asOf()).isEqualTo(Instant.parse("2026-12-15T08:00:00Z"));
        fantasyCalc.verify(2, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
    }

    @Test
    void retriesTransientFailuresWithBackoff() {
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).inScenario("flaky").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503)).willSetStateTo("recovering"));
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).inScenario("flaky").whenScenarioStateIs("recovering")
                .willReturn(aResponse().withStatus(502)).willSetStateTo("up"));
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).inScenario("flaky").whenScenarioStateIs("up")
                .willReturn(okJson(Fixtures.read("fantasycalc/values_current.json"))));

        Cached<ValueSnapshot> result = provider.values(ONE_QB_12_TEAM_STANDARD);

        assertThat(result.stale()).isFalse();
        assertThat(result.data().players()).isNotEmpty();
        fantasyCalc.verify(3, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
    }

    @Test
    void servesLastSnapshotMarkedStaleWhenSourceIsDown() {
        stubValues();
        provider.values(ONE_QB_12_TEAM_STANDARD);
        fantasyCalc.resetAll();
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).willReturn(serverError()));
        clock.advance(Duration.ofHours(30));

        Cached<ValueSnapshot> result = provider.values(ONE_QB_12_TEAM_STANDARD);

        assertThat(result.stale()).isTrue();
        assertThat(result.age(clock)).isEqualTo(Duration.ofHours(30));
        assertThat(result.data().players()).hasSize(397);
        fantasyCalc.verify(3, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
        assertThat(refreshLog.get("fantasycalc:dynasty-qb1-t12-ppr0")).get().satisfies(status -> {
            assertThat(status.succeeded()).isFalse();
            assertThat(status.lastSuccessAt()).isEqualTo(Instant.parse("2026-12-14T12:00:00Z"));
        });

        // During the cooldown, requests get the stale copy without waiting on FantasyCalc again.
        provider.values(ONE_QB_12_TEAM_STANDARD);
        fantasyCalc.verify(3, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
    }

    @Test
    void doesNotRetryClientErrors() {
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).willReturn(aResponse().withStatus(400)));

        assertThatThrownBy(() -> provider.values(ONE_QB_12_TEAM_STANDARD)).isInstanceOf(UpstreamUnavailableException.class);
        fantasyCalc.verify(1, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
    }

    @Test
    void timesOutSlowResponses() {
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).willReturn(okJson("[]").withFixedDelay(2_000)));

        assertThatThrownBy(() -> provider.values(ONE_QB_12_TEAM_STANDARD)).isInstanceOf(UpstreamUnavailableException.class);
        fantasyCalc.verify(3, getRequestedFor(urlPathEqualTo(VALUES_PATH)));
    }

    @Test
    void emptyResponseKeepsPreviousSnapshot() {
        stubValues();
        provider.values(ONE_QB_12_TEAM_STANDARD);
        fantasyCalc.resetAll();
        fantasyCalc.stubFor(get(urlPathEqualTo(VALUES_PATH)).willReturn(okJson("[]")));
        clock.advance(Duration.ofDays(2));

        Cached<ValueSnapshot> result = provider.values(ONE_QB_12_TEAM_STANDARD);

        assertThat(result.stale()).isTrue();
        assertThat(result.data().players()).hasSize(397);
        assertThat(snapshots.snapshots).hasSize(1);
    }

    @Test
    void prunesSnapshotsPastRetention() {
        stubValues();
        provider.values(ONE_QB_12_TEAM_STANDARD);
        clock.advance(Duration.ofDays(8));
        provider.values(ONE_QB_12_TEAM_STANDARD);

        assertThat(snapshots.snapshots).hasSize(1);
        assertThat(snapshots.snapshots.getFirst().fetchedAt()).isEqualTo(clock.instant());
    }

    @Test
    void exactFormatHasNoApproximations() {
        ValueFormat format = provider.formatFor(league(12, slots("QB", "RB", "RB", "WR", "WR", "TE", "FLEX", "SUPER_FLEX", "BN"), 1, 0));

        assertThat(format).isEqualTo(ValueFormat.exact(2, 12, 1));
        assertThat(format.key()).isEqualTo("dynasty-qb2-t12-ppr1");
    }

    @Test
    void twoQbLeagueCountsAsSuperflex() {
        assertThat(provider.formatFor(league(10, slots("QB", "QB", "RB", "WR", "TE", "FLEX"), 0.5, 0)).numQbs()).isEqualTo(2);
        assertThat(provider.formatFor(league(10, slots("QB", "RB", "WR", "TE", "FLEX"), 0.5, 0)).numQbs()).isEqualTo(1);
    }

    @Test
    void unsupportedSettingsAreRoundedAndFlagged() {
        ValueFormat format = provider.formatFor(league(11, slots("QB", "RB", "WR", "TE", "FLEX", "IDP_FLEX", "BN"), 0.75, 0.5));

        assertThat(format.numTeams()).isEqualTo(12);   // 11 is equidistant from 10 and 12; rounds up
        assertThat(format.ppr()).isEqualTo(1.0);       // 0.75 rounds to the nearest half point
        assertThat(format.isApproximate()).isTrue();
        assertThat(format.approximations()).hasSize(4)
                .anyMatch(s -> s.contains("12-team"))
                .anyMatch(s -> s.contains("PPR"))
                .anyMatch(s -> s.contains("TE premium"))
                .anyMatch(s -> s.contains("IDP"));
        assertThat(provider.formatFor(league(16, slots("QB"), 1, 0)).numTeams()).isEqualTo(14);
        assertThat(provider.formatFor(league(8, slots("QB"), 1, 0)).numTeams()).isEqualTo(10);
    }

    private static List<RosterSlot> slots(String... raw) {
        return java.util.Arrays.stream(raw).map(RosterSlot::parse).toList();
    }

    private static League league(int teams, List<RosterSlot> slots, double ppr, double tePremium) {
        return new League("1", "Test", 2026, LeagueStatus.IN_SEASON, true, teams, slots, new ScoringFormat(ppr, tePremium), 4, null);
    }
}
