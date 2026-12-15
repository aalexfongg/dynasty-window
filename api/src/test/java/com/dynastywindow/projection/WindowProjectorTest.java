package com.dynastywindow.projection;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.LeagueStatus;
import com.dynastywindow.domain.LineupSpot;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.ProjectedPlayer;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.ScoringFormat;
import com.dynastywindow.domain.SeasonProjection;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.TeamProjection;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.domain.ValuedPick;
import com.dynastywindow.domain.WindowTier;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A four-team fixture league small enough to check by hand. Every expected number below is worked out in the
 * comments.
 *
 * <p>Settings: lineup QB, RB, WR, FLEX plus two bench spots; bench weight 0.2; pick weight 0.5. The only age curve
 * is RB: flat up to 26, then 0.6 at 27 and 0.3 at 28 and beyond. Every other position keeps its value. Ages are
 * whole years so the math stays exact. Labels: with four teams, rank 1 is Contender, 2 Fringe, 3 Retool, 4 Rebuild,
 * and moving 2 spots is a trend.
 */
class WindowProjectorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private static final List<RosterSlot> SLOTS = List.of(RosterSlot.QB, RosterSlot.RB, RosterSlot.WR, RosterSlot.FLEX,
            RosterSlot.BENCH, RosterSlot.BENCH);

    private static final ProjectorProperties PROPS = new ProjectorProperties(0.2, 0.5, 0.0,
            Map.of(Position.RB, Map.of(26.0, 1.0, 27.0, 0.6, 28.0, 0.3)),
            new ProjectorProperties.Labels(0.25, 0.5, 0.75, 0.5));

    private final Map<String, Player> players = new HashMap<>();
    private final List<PlayerValue> values = new ArrayList<>();

    private String player(String id, Position position, Integer age, int value) {
        players.put(id, new Player(id, id.toUpperCase(), position, "FA", null, age, 1, "Active"));
        if (value > 0) {
            values.add(new PlayerValue(id, id.toUpperCase(), position, value, value, 1, 1, 0));
        }
        return id;
    }

    private static Team team(int rosterId, String name, List<String> playerIds) {
        return new Team(rosterId, "owner" + rosterId, "Owner " + rosterId, name, playerIds, List.of(), List.of(), List.of(),
                new Team.Record(0, 0, 0, 0));
    }

    private Projection project(LeagueStatus status) {
        // Team 1: an old contender. Its RBs are 26 now and fall off the curve.
        Team t1 = team(1, "Old Contender", List.of(
                player("a", Position.QB, 30, 60), player("b", Position.RB, 26, 100), player("c", Position.WR, 27, 80),
                player("d", Position.RB, 26, 50), player("e", Position.WR, 25, 10)));
        // Team 2: young players and extra picks.
        Team t2 = team(2, "Young Rebuilder", List.of(
                player("f", Position.QB, 24, 30), player("g", Position.RB, 22, 40), player("h", Position.WR, 22, 50),
                player("i", Position.WR, 23, 30)));
        // Team 3: steady middle of the pack; its TE fills FLEX.
        Team t3 = team(3, "Middle", List.of(
                player("j", Position.QB, 28, 40), player("k", Position.RB, 24, 60), player("l", Position.WR, 26, 60),
                player("m", Position.TE, 26, 20)));
        // Team 4: thin roster. Nobody is eligible for FLEX, and one WR has no known age.
        Team t4 = team(4, "Thin", List.of(
                player("n", Position.QB, 29, 20), player("o", Position.RB, 25, 30), player("p", Position.WR, null, 40),
                player("q", Position.K, 30, 0)));

        List<DraftPick> picks = new ArrayList<>(List.of(
                new DraftPick(2027, 1, 1, 2),   // team 2 owns team 1's 2027 1st
                new DraftPick(2027, 1, 2, 2),
                new DraftPick(2027, 1, 3, 3),
                new DraftPick(2027, 1, 4, 4)));
        for (int r = 1; r <= 4; r++) {
            picks.add(new DraftPick(2028, 1, r, r));
            picks.add(new DraftPick(2029, 1, r, r));   // outside the three projected seasons
        }

        ValueSnapshot snapshot = new ValueSnapshot("test", ValueFormat.exact(1, 12, 1), Instant.EPOCH, values, List.of(
                new PickValue("2027 1st (Early)", 2027, 1, PickTier.EARLY, null, 100),
                new PickValue("2027 1st (Mid)", 2027, 1, PickTier.MID, null, 60),
                new PickValue("2027 1st (Late)", 2027, 1, PickTier.LATE, null, 40),
                new PickValue("2027 1st", 2027, 1, PickTier.UNKNOWN, null, 60),
                new PickValue("2028 1st", 2028, 1, PickTier.UNKNOWN, null, 50),
                new PickValue("2029 1st", 2029, 1, PickTier.UNKNOWN, null, 45)));

        League league = new League("L1", "Fixture League", 2026, status, true, 4, SLOTS, new ScoringFormat(1, 0), 1, null);
        return new WindowProjector(PROPS).project(league, List.of(t1, t2, t3, t4), picks, new PlayerCatalog(players), snapshot, TODAY);
    }

    private static TeamProjection team(Projection p, int rosterId) {
        return p.teams().stream().filter(t -> t.rosterId() == rosterId).findFirst().orElseThrow();
    }

    private static List<Integer> strengths(TeamProjection t) {
        return t.seasons().stream().map(SeasonProjection::strength).toList();
    }

    private static List<Integer> ranks(TeamProjection t) {
        return t.seasons().stream().map(SeasonProjection::rank).toList();
    }

    private static List<String> starterIds(SeasonProjection s) {
        return s.starters().stream().map(LineupSpot::player).map(p -> p == null ? "-" : p.playerId()).toList();
    }

    @Test
    void projectsThreeSeasonsFromTheLeagueSeason() {
        Projection p = project(LeagueStatus.IN_SEASON);

        assertThat(p.seasons()).containsExactly(2026, 2027, 2028);
        assertThat(p.teams()).extracting(TeamProjection::rosterId).containsExactly(1, 3, 2, 4);
    }

    @Test
    void oldContenderDeclinesWithItsRunningBacks() {
        TeamProjection t1 = team(project(LeagueStatus.IN_SEASON), 1);

        // 2026: starters QB a 60 + RB b 100 + WR c 80 + FLEX d 50 = 290; bench e 10 x 0.2 = 2. No picks.
        SeasonProjection now = t1.season(0);
        assertThat(starterIds(now)).containsExactly("a", "b", "c", "d");
        assertThat(now.starterValue()).isEqualTo(290);
        assertThat(now.benchValue()).isEqualTo(2);
        assertThat(now.pickValue()).isZero();
        // (30 + 26 + 27 + 26) / 4 = 27.25, rounded to one decimal for display.
        assertThat(now.averageStarterAge()).isEqualTo(27.3);

        // 2027: b and d turn 27 (x0.6): 60 + 60 + 80 + 30 = 230, + 2 bench = 232. Team 1 traded its 2027 1st.
        SeasonProjection next = t1.season(1);
        ProjectedPlayer b = next.starters().get(1).player();
        assertThat(b.age()).isEqualTo(27.0);
        assertThat(b.marketValue()).isEqualTo(100);
        assertThat(b.projectedValue()).isEqualTo(60);
        // 2028: b and d turn 28 (x0.3): 60 + 30 + 80 + 15 = 185, + 2 bench, + 2028 1st 50 x 0.5 = 25 -> 212.
        assertThat(strengths(t1)).containsExactly(292, 232, 212);
        assertThat(ranks(t1)).containsExactly(1, 1, 3);

        assertThat(t1.window().tier()).isEqualTo(WindowTier.CONTENDER);
        assertThat(t1.window().label()).isEqualTo("Contender (closing window)");
        assertThat(t1.window().reasons()).first().isEqualTo("Projected 1st of 4 in 2026, which is contender range.");
        assertThat(t1.window().reasons()).contains("Drops to 3rd by 2028 (2 spots).");
    }

    @Test
    void picksArePricedByOriginalTeamsRankAndCountFromTheirDraftSeason() {
        Projection p = project(LeagueStatus.IN_SEASON);
        TeamProjection t2 = team(p, 2);

        // Player-only ranks in 2026: team 1 (292), team 3 (180), team 2 (150), team 4 (90). With 4 teams, rank 1
        // picks 4th (Late), ranks 2-3 pick 3rd and 2nd (Mid), rank 4 picks 1st (Early).
        // Team 2 owns team 1's 2027 1st (Late, 40) and its own (Mid, 60): (40 + 60) x 0.5 = 50 from 2027.
        assertThat(t2.season(0).picks()).isEmpty();
        assertThat(t2.season(1).picks()).extracting(ValuedPick::label).containsExactly("2027 1st (Mid)", "2027 1st (Late)");
        assertThat(t2.season(1).pickValue()).isEqualTo(50);
        // 2028 adds its own 2028 1st (50 x 0.5). The 2029 pick is never counted.
        assertThat(t2.season(2).picks()).extracting(ValuedPick::label)
                .containsExactly("2027 1st (Mid)", "2027 1st (Late)", "2028 1st");
        assertThat(t2.season(2).pickValue()).isEqualTo(75);
        // Players: QB f 30 + RB g 40 + WR h 50 + FLEX i 30 = 150, flat (no QB/WR curve, g is under 26).
        assertThat(strengths(t2)).containsExactly(150, 200, 225);

        // Team 4 is weakest, so its own 2027 1st is Early: 100 x 0.5 = 50.
        assertThat(team(p, 4).season(1).picks()).extracting(ValuedPick::label, ValuedPick::value)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("2027 1st (Early)", 100));
    }

    @Test
    void ranksAndLabelsEveryTeam() {
        Projection p = project(LeagueStatus.IN_SEASON);

        // Team 3: 40 + 60 + 60 + TE 20 = 180; + 2027 1st (Mid) 30 in 2027; + 2028 1st 25 in 2028.
        assertThat(strengths(team(p, 3))).containsExactly(180, 210, 235);
        // Team 4: 20 + 30 + 40 = 90 with FLEX empty; + Early 1st 50 in 2027. In 2028 RB o turns 27 (30 x 0.6 = 18):
        // 20 + 18 + 40 = 78, + 50 + 2028 1st 25 = 153.
        assertThat(strengths(team(p, 4))).containsExactly(90, 140, 153);

        // 2028 order: team 3 (235), team 2 (225), team 1 (212), team 4 (153).
        assertThat(ranks(team(p, 2))).containsExactly(3, 3, 2);
        assertThat(ranks(team(p, 3))).containsExactly(2, 2, 1);
        assertThat(ranks(team(p, 4))).containsExactly(4, 4, 4);

        assertThat(team(p, 2).window().label()).isEqualTo("Retool");
        assertThat(team(p, 3).window().label()).isEqualTo("Fringe");
        assertThat(team(p, 4).window().label()).isEqualTo("Rebuild");
        assertThat(team(p, 1).seasons()).extracting(SeasonProjection::tier)
                .containsExactly(WindowTier.CONTENDER, WindowTier.CONTENDER, WindowTier.RETOOL);
    }

    @Test
    void emptySlotAndUnknownAgeAreHandled() {
        SeasonProjection t4 = team(project(LeagueStatus.IN_SEASON), 4).season(0);

        assertThat(starterIds(t4)).containsExactly("n", "o", "p", "-");
        assertThat(t4.bench()).extracting(ProjectedPlayer::playerId).containsExactly("q");
        // Average over starters with a known age: n 29 and o 25 (p has no age).
        assertThat(t4.averageStarterAge()).isEqualTo(27.0);
    }

    @Test
    void afterTheSeasonEndsProjectionStartsNextSeasonAndCountsTheUpcomingDraft() {
        Projection p = project(LeagueStatus.COMPLETE);

        assertThat(p.seasons()).containsExactly(2027, 2028, 2029);
        // Team 2's two 2027 1sts now count in the first projected season.
        assertThat(team(p, 2).season(0).pickValue()).isEqualTo(50);
        // And the 2029 pick counts in the last one: (40 + 60 + 50 + 45) x 0.5 = 97.5, rounded to 98.
        assertThat(team(p, 2).season(2).pickValue()).isEqualTo(98);
    }
}
