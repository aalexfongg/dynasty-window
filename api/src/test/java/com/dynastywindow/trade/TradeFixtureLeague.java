package com.dynastywindow.trade;

import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.LeagueStatus;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.ScoringFormat;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.projection.ProjectorProperties;
import com.dynastywindow.projection.WindowProjector;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A four-team league built to match the brief "I'm thin at QB and deep at WR/RB; find a partner deep at QB and thin
 * at WR/RB". No age curves, so every player is worth the same in all three seasons and the math stays checkable.
 *
 * <p>Lineup: QB, RB, RB, WR, WR, FLEX (RB/WR/TE), six bench spots. Bench weight 0.2, pick weight 0.5.
 * <ul>
 *   <li><b>1 Me:</b> a weak QB (4,000) and no backup; RBs 10,000 / 9,000 / 8,000 / 7,500; WRs 10,000 / 9,000 /
 *       8,500 / 7,000 / 6,500. WR 8,500 takes FLEX, so two RBs and two WRs are startable backups: deep at both.</li>
 *   <li><b>2 QB-rich:</b> QBs 10,000 / 8,000 / 7,000 (two startable backups: deep); RBs and WRs 5,000 / 3,000, and
 *       nobody left for FLEX: thin at both.</li>
 *   <li><b>3 Deep everywhere:</b> QBs 10,000 / 9,000 / 8,500 and as deep as me at RB and WR. Complements nobody.</li>
 *   <li><b>4 One backup:</b> QB 9,000 with a single backup QB 7,500 and thin RB/WR. Selling that backup would strip
 *       its only one, so it can't be offered alone.</li>
 * </ul>
 * League medians: QB1 (4,000, 9,000, 10,000, 10,000) = 9,500, so the startable QB bar is 0.6 x 9,500 = 5,700. RB2 and
 * WR2 (9,000, 3,000, 9,000, 5,000) = 7,000, so their bar is 4,200.
 */
public final class TradeFixtureLeague {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    static final List<RosterSlot> SLOTS = List.of(RosterSlot.QB, RosterSlot.RB, RosterSlot.RB, RosterSlot.WR,
            RosterSlot.WR, RosterSlot.FLEX, RosterSlot.BENCH, RosterSlot.BENCH, RosterSlot.BENCH, RosterSlot.BENCH,
            RosterSlot.BENCH, RosterSlot.BENCH);
    static final ProjectorProperties PROJECTOR = new ProjectorProperties(0.2, 0.5, 0.0, Map.of(),
            new ProjectorProperties.Labels(0.25, 0.5, 0.75, 0.5));

    private final Map<String, Player> players = new HashMap<>();
    private final List<PlayerValue> values = new ArrayList<>();

    private String p(String id, Position position, int age, int value) {
        players.put(id, new Player(id, id, position, "FA", null, age, 3, "Active"));
        values.add(new PlayerValue(id, id, position, value, value, 1, 1, 0));
        return id;
    }

    private static Team team(int rosterId, List<String> ids) {
        return new Team(rosterId, "user" + rosterId, "Owner " + rosterId, "Team " + rosterId, ids, List.of(), List.of(),
                List.of(), new Team.Record(0, 0, 0, 0));
    }

    public Projection project() {
        Team me = team(1, List.of(
                p("MeQB", Position.QB, 30, 4000),
                p("MeRB1", Position.RB, 24, 10000), p("MeRB2", Position.RB, 25, 9000),
                p("MeRB3", Position.RB, 26, 8000), p("MeRB4", Position.RB, 23, 7500),
                p("MeWR1", Position.WR, 25, 10000), p("MeWR2", Position.WR, 26, 9000), p("MeWR3", Position.WR, 27, 8500),
                p("MeWR4", Position.WR, 24, 7000), p("MeWR5", Position.WR, 23, 6500)));
        Team qbRich = team(2, List.of(
                p("T2QB1", Position.QB, 28, 10000), p("T2QB2", Position.QB, 27, 8000), p("T2QB3", Position.QB, 29, 7000),
                p("T2RB1", Position.RB, 25, 5000), p("T2RB2", Position.RB, 26, 3000),
                p("T2WR1", Position.WR, 25, 5000), p("T2WR2", Position.WR, 26, 3000)));
        Team deep = team(3, List.of(
                p("T3QB1", Position.QB, 28, 10000), p("T3QB2", Position.QB, 27, 9000), p("T3QB3", Position.QB, 29, 8500),
                p("T3RB1", Position.RB, 24, 10000), p("T3RB2", Position.RB, 25, 9000),
                p("T3RB3", Position.RB, 26, 8000), p("T3RB4", Position.RB, 23, 7500),
                p("T3WR1", Position.WR, 25, 10000), p("T3WR2", Position.WR, 26, 9000), p("T3WR3", Position.WR, 27, 8500),
                p("T3WR4", Position.WR, 24, 7000), p("T3WR5", Position.WR, 23, 6500)));
        Team oneBackup = team(4, List.of(
                p("T4QB1", Position.QB, 28, 9000), p("T4QB2", Position.QB, 27, 7500),
                p("T4RB1", Position.RB, 25, 6000), p("T4RB2", Position.RB, 26, 5000),
                p("T4WR1", Position.WR, 25, 6000), p("T4WR2", Position.WR, 26, 5000)));
        League league = new League("TL", "Trade Fixture", 2026, LeagueStatus.IN_SEASON, true, 4, SLOTS,
                new ScoringFormat(1, 0), 1, null);
        ValueSnapshot snapshot = new ValueSnapshot("test", ValueFormat.exact(1, 12, 1), Instant.EPOCH, values,
                List.of(new PickValue("2027 1st", 2027, 1, PickTier.UNKNOWN, null, 3000)));
        List<DraftPick> picks = List.<DraftPick>of();
        return new WindowProjector(PROJECTOR).project(league, List.of(me, qbRich, deep, oneBackup), picks,
                new PlayerCatalog(players), snapshot, TODAY);
    }

    /** What {@link TradeService} returns for roster 1, with the given freshness, for controller tests. */
    public static TradeService.Result result(Instant asOf) throws java.io.IOException {
        TradeProperties props = TradePropertiesTest.shipped();
        Projection projection = new TradeFixtureLeague().project();
        LeagueModel model = new LeagueModel(projection, SLOTS, props);
        DepthAnalyzer depth = new DepthAnalyzer(model, props.depth());
        var suggestions = new TradeFinder(props).find(model, depth, 1, Map.of(), 0);
        var teams = model.teams().stream().map(t -> new TradeService.TeamOutlook(t.rosterId(), t.projection().teamName(),
                t.projection().ownerName(), t.projection().window(), t.weights(), (int) Math.round(t.windowStrength()),
                depth.depthList(t.rosterId()), t.rosterId() == 1 ? 0 : depth.complementarity(1, t.rosterId()), null)).toList();
        var projected = new com.dynastywindow.projection.ProjectionService.Result(projection, ValueFormat.exact(1, 12, 1),
                "FantasyCalc", com.dynastywindow.domain.Cached.fresh("league", asOf),
                com.dynastywindow.domain.Cached.fresh("players", asOf), com.dynastywindow.domain.Cached.fresh("values", asOf));
        var history = new TradeHistoryService.History(Map.of(), List.of(2026, 2025), 3, true, asOf, false);
        return new TradeService.Result(projected, 1, teams, suggestions, history);
    }
}
