package com.dynastywindow.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.dynastywindow.domain.DepthStatus;
import com.dynastywindow.domain.ManagerProfile;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.TradeAsset;
import com.dynastywindow.domain.TradeSuggestion;
import com.dynastywindow.domain.WindowTier;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The trade engine on {@link TradeFixtureLeague}; every expected number is worked out in the comments. */
class TradeFinderTest {

    private TradeProperties props;
    private LeagueModel model;
    private DepthAnalyzer depth;
    private TradeFinder finder;

    @BeforeEach
    void setUp() throws IOException {
        props = TradePropertiesTest.shipped();
        Projection projection = new TradeFixtureLeague().project();
        model = new LeagueModel(projection, TradeFixtureLeague.SLOTS, props);
        depth = new DepthAnalyzer(model, props.depth());
        finder = new TradeFinder(props);
    }

    @Test
    void windowsComeFromTheProjection() {
        // Strengths: deep team 65,800 > me 56,300 > one-backup 32,500 > QB-rich 29,000.
        assertThat(model.team(3).projection().window().tier()).isEqualTo(WindowTier.CONTENDER);
        assertThat(model.team(1).projection().window().tier()).isEqualTo(WindowTier.FRINGE);
        assertThat(model.team(4).projection().window().tier()).isEqualTo(WindowTier.RETOOL);
        assertThat(model.team(2).projection().window().tier()).isEqualTo(WindowTier.REBUILD);
        // Flat values, so window-weighted strength equals every season's strength whatever the weights.
        assertThat(model.team(1).windowStrength()).isCloseTo(56_300, within(0.5));
        assertThat(model.team(2).windowStrength()).isCloseTo(29_000, within(0.5));
    }

    @Test
    void depthFindsThinAndDeepGroups() {
        var me = depth.depth(1);
        // QB 4,000 against a 9,500 median: 5,500 short (58%), and no backup.
        assertThat(me.get(Position.QB).status()).isEqualTo(DepthStatus.THIN);
        assertThat(me.get(Position.QB).weakestSlot()).isEqualTo("QB");
        assertThat(me.get(Position.QB).shortfall()).isEqualTo(5500);
        assertThat(me.get(Position.QB).medianStarterValue()).isEqualTo(9500);
        // WR 8,500 takes FLEX, leaving RBs 8,000 and 7,500 and WRs 7,000 and 6,500 above the 4,200 bar.
        assertThat(me.get(Position.RB).status()).isEqualTo(DepthStatus.DEEP);
        assertThat(me.get(Position.RB).startableBackups()).isEqualTo(2);
        assertThat(me.get(Position.RB).backupValue()).isEqualTo(15_500);
        assertThat(me.get(Position.WR).status()).isEqualTo(DepthStatus.DEEP);

        var qbRich = depth.depth(2);
        assertThat(qbRich.get(Position.QB).status()).isEqualTo(DepthStatus.DEEP);
        // RBs 5,000 and 3,000 against medians 8,000 and 7,000: 7,000 short of 15,000, worst at RB2.
        assertThat(qbRich.get(Position.RB).status()).isEqualTo(DepthStatus.THIN);
        assertThat(qbRich.get(Position.RB).weakestSlot()).isEqualTo("RB2");
        assertThat(qbRich.get(Position.RB).shortfall()).isEqualTo(7000);

        // One startable backup and starters close enough to the median: solid, not deep.
        assertThat(depth.depth(4).get(Position.QB).status()).isEqualTo(DepthStatus.SOLID);
        assertThat(depth.depth(4).get(Position.QB).startableBackups()).isEqualTo(1);
    }

    @Test
    void complementaryPartnersScoreHigher() {
        assertThat(depth.complementarity(1, 2)).isGreaterThan(depth.complementarity(1, 3));
        assertThat(depth.complementarity(1, 2)).isGreaterThan(depth.complementarity(1, 4));
    }

    @Test
    void reScoresBothRostersLikeTheProjector() {
        LeagueModel.TeamModel me = model.team(1);
        LeagueModel.TeamModel qbRich = model.team(2);
        LeagueModel.Asset wr = asset(me, "MeWR4");
        LeagueModel.Asset qb = asset(qbRich, "T2QB3");

        // Me: QB 7,000 replaces 4,000 (+3,000), the old QB goes to the bench (+800), WR 7,000 leaves it (-1,400).
        LeagueModel.Evaluation meAfter = model.evaluate(swap(me.players(), wr, qb), me.picks(), me.weights());
        assertThat(meAfter.strength()).containsExactly(58_700, 58_700, 58_700);
        // Them: the WR starts and pushes the 3,000 WR into the empty FLEX (+7,000), their QB3 leaves the bench (-1,400).
        LeagueModel.Evaluation themAfter = model.evaluate(swap(qbRich.players(), qb, wr), qbRich.picks(), qbRich.weights());
        assertThat(themAfter.strength()).containsExactly(34_600, 34_600, 34_600);
    }

    @Test
    void findsTheComplementaryPartnerForAThinQbDeepWrRbTeam() {
        List<TradeSuggestion> suggestions = finder.find(model, depth, 1, Map.of(), 0);

        assertThat(suggestions).isNotEmpty();
        TradeSuggestion best = suggestions.getFirst();
        assertThat(best.partnerRosterId()).isEqualTo(2);
        assertThat(best.get()).extracting(TradeAsset::position).contains(Position.QB);
        assertThat(best.give()).extracting(TradeAsset::position).allMatch(p -> p == Position.RB || p == Position.WR);
        assertThat(best.mine().changePct()).isPositive();
        assertThat(best.partner().changePct()).isPositive();
        assertThat(best.reasons()).anyMatch(r -> r.startsWith("You're thin at QB (QB below the league median, the 4th-best QB room)"));
        assertThat(best.reasons()).anyMatch(r -> r.startsWith("They're rebuilding and thin at"));
    }

    @Test
    void neverSellsIntoADeepGroupOrStripsTheOnlyBackup() {
        List<TradeSuggestion> suggestions = finder.find(model, depth, 1, Map.of(), 0);

        // The deep team needs nothing I can spare, so nothing is suggested with it.
        assertThat(suggestions).noneMatch(s -> s.partnerRosterId() == 3);
        // Team 4's backup QB is its only one; it can't go without a QB coming back.
        assertThat(suggestions).filteredOn(s -> s.partnerRosterId() == 4)
                .noneMatch(s -> s.get().stream().anyMatch(a -> a.id().equals("T4QB2")));
        // The QB-rich team keeps at least one startable backup QB.
        assertThat(suggestions).filteredOn(s -> s.partnerRosterId() == 2)
                .allMatch(s -> s.get().stream().filter(a -> a.position() == Position.QB).count() <= 1);
    }

    @Test
    void everySuggestionImprovesBothTeams() {
        for (int rosterId = 1; rosterId <= 4; rosterId++) {
            for (TradeSuggestion s : finder.find(model, depth, rosterId, Map.of(), 0)) {
                assertThat(s.mine().after()).isGreaterThan(s.mine().before());
                assertThat(s.partner().after()).isGreaterThan(s.partner().before());
                assertThat(s.fairness().ratio()).isGreaterThanOrEqualTo(props.fairness().minFairness());
            }
        }
    }

    @Test
    void windowFitRewardsPicksAndYouthForRebuildersAndVeteransForContenders() {
        LeagueModel.Asset pick = pick(3000);
        LeagueModel.Asset young = player(Position.WR, 22.0, 3000);
        LeagueModel.Asset vet = player(Position.RB, 28.0, 3000);
        LeagueModel.Asset prime = player(Position.WR, 26.0, 3000);

        assertThat(finder.windowFit(WindowTier.REBUILD, List.of(pick))).isEqualTo(1.0);
        assertThat(finder.windowFit(WindowTier.REBUILD, List.of(young))).isEqualTo(1.0);
        assertThat(finder.windowFit(WindowTier.REBUILD, List.of(vet))).isEqualTo(-1.0);
        assertThat(finder.windowFit(WindowTier.RETOOL, List.of(pick, vet))).isEqualTo(0.0);
        assertThat(finder.windowFit(WindowTier.CONTENDER, List.of(vet))).isEqualTo(1.0);
        assertThat(finder.windowFit(WindowTier.CONTENDER, List.of(prime))).isEqualTo(1.0);
        assertThat(finder.windowFit(WindowTier.CONTENDER, List.of(pick))).isEqualTo(-1.0);
        assertThat(finder.windowFit(WindowTier.CONTENDER, List.of(young))).isEqualTo(0.0);
        assertThat(finder.windowFit(WindowTier.FRINGE, List.of(pick))).isEqualTo(-0.5);
    }

    @Test
    void tradeHistoryNudgesAcceptanceWithinTheCap() {
        // Traded for 4 picks and sold none: lean +1. Twice the league's trade rate: log2((2 + .25) / (1 + .25)) = 0.85.
        ManagerProfile pickBuyer = new ManagerProfile("u", 2, 4, 2.0, 2, 2, 4, 0,
                Map.of(Position.RB, 2), Map.of(), null, null, List.of());
        TradeFinder.ProfileSignal getsPick = finder.profileSignal(pickBuyer, 1.0, List.of(pick(3000)), List.of(player(Position.WR, 27.0, 3000)));
        // activity 0.3 x 0.85 = 0.25, picks 0.4 x 1 = 0.4: 0.65, under the 0.75 cap.
        assertThat(getsPick.nudge()).isCloseTo(0.65, within(0.01));
        assertThat(getsPick.reasons()).contains("They've traded for 4 picks before.");

        TradeFinder.ProfileSignal sendsPick = finder.profileSignal(pickBuyer, 1.0, List.of(player(Position.WR, 27.0, 3000)), List.of(pick(3000)));
        // Activity +0.25, picks going the wrong way -0.4.
        assertThat(sendsPick.nudge()).isCloseTo(-0.15, within(0.01));

        // Buying an RB, which they've done twice, adds position 0.3 x 1/2; the total is capped at 0.75.
        TradeFinder.ProfileSignal pickAndRb = finder.profileSignal(pickBuyer, 1.0,
                List.of(pick(3000), player(Position.RB, 24.0, 3000)), List.of());
        assertThat(pickAndRb.nudge()).isEqualTo(0.75);
        assertThat(pickAndRb.reasons()).contains("They've acquired 2 RBs in past trades.");

        assertThat(finder.profileSignal(null, 1.0, List.of(pick(1)), List.of())).isEqualTo(TradeFinder.ProfileSignal.NONE);
    }

    @Test
    void sidesSkipTinyThrowIns() {
        List<List<LeagueModel.Asset>> sides = TradeFinder.sides(List.of(pick(5000), pick(2000), pick(500)), 0.2);
        // Three singles; 5,000 + 2,000 and 2,000 + 500 qualify; 5,000 + 500 (10%) doesn't.
        assertThat(sides).hasSize(5);
    }

    private static LeagueModel.Asset asset(LeagueModel.TeamModel team, String id) {
        return team.players().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<LeagueModel.Asset> swap(List<LeagueModel.Asset> roster, LeagueModel.Asset out, LeagueModel.Asset in) {
        List<LeagueModel.Asset> result = new ArrayList<>(roster);
        result.remove(out);
        result.add(in);
        return result;
    }

    private static int counter;

    private static LeagueModel.Asset pick(int value) {
        String id = "pick:2027:1:" + (++counter);
        return new LeagueModel.Asset(new TradeAsset(TradeAsset.Kind.PICK, id, "2027 1st", null, null, null, value), 9,
                null, null, new int[] {0, value, value}, 2027);
    }

    private static LeagueModel.Asset player(Position position, Double age, int value) {
        String id = "p" + (++counter);
        return new LeagueModel.Asset(new TradeAsset(TradeAsset.Kind.PLAYER, id, id, position, "FA", age, value), 9,
                position, age, new int[] {value, value, value}, 0);
    }
}
