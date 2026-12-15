package com.dynastywindow.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.DepthStatus;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.LeagueStatus;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.PositionDepth;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.ScoringFormat;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.projection.WindowProjector;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Positional strength on a six-team league (same lineup as {@link TradeFixtureLeague}: QB, 2 RB, 2 WR, FLEX). With
 * six teams the top two rooms are strong and only ranks 4 to 6 can be thin.
 *
 * <p>Regression: team 1 has the league's best WRs (9,000 / 8,500 / 8,000, the third in FLEX) and no WR on the bench.
 * The first version of the depth check called that "thin at WR" because it had no startable backup.
 */
class DepthAnalyzerTest {

    private final Map<String, Player> players = new HashMap<>();
    private final List<PlayerValue> values = new ArrayList<>();
    private DepthAnalyzer depth;

    private String p(String id, Position position, int value) {
        players.put(id, new Player(id, id, position, "FA", null, 26, 3, "Active"));
        values.add(new PlayerValue(id, id, position, value, value, 1, 1, 0));
        return id;
    }

    private Team team(int rosterId, int qb, int[] rbs, int[] wrs) {
        List<String> ids = new ArrayList<>();
        ids.add(p("t" + rosterId + "qb", Position.QB, qb));
        for (int i = 0; i < rbs.length; i++) {
            ids.add(p("t" + rosterId + "rb" + i, Position.RB, rbs[i]));
        }
        for (int i = 0; i < wrs.length; i++) {
            ids.add(p("t" + rosterId + "wr" + i, Position.WR, wrs[i]));
        }
        return new Team(rosterId, "u" + rosterId, "Owner " + rosterId, "Team " + rosterId, ids, List.of(), List.of(),
                List.of(), new Team.Record(0, 0, 0, 0));
    }

    @BeforeEach
    void setUp() throws IOException {
        List<Team> teams = List.of(
                // Elite WR trio, no WR on the bench.
                team(1, 6000, new int[] {5000, 4000}, new int[] {9000, 8500, 8000}),
                // A good WR room with one startable backup (WR 4,000 >= 0.6 x 5,500 median WR2 = 3,300).
                team(2, 6000, new int[] {6000, 5000, 4500}, new int[] {7000, 6500, 4000}),
                // Average WRs, no backup, but in the top half: solid, not thin.
                team(3, 6000, new int[] {6000, 5000, 4500}, new int[] {6000, 5500}),
                team(4, 6000, new int[] {6000, 5000, 4500}, new int[] {5500, 5000}),
                team(5, 6000, new int[] {6000, 5000, 4500}, new int[] {5000, 5000}),
                // Weak WRs: far below the medians and bottom of the league.
                team(6, 6000, new int[] {6000, 5000, 4500}, new int[] {2000, 1500}));
        League league = new League("DL", "Depth League", 2026, LeagueStatus.IN_SEASON, true, 6, TradeFixtureLeague.SLOTS,
                new ScoringFormat(1, 0), 1, null);
        ValueSnapshot snapshot = new ValueSnapshot("test", ValueFormat.exact(1, 12, 1), Instant.EPOCH, values, List.of());
        Projection projection = new WindowProjector(TradeFixtureLeague.PROJECTOR).project(league, teams, List.of(),
                new PlayerCatalog(players), snapshot, TradeFixtureLeague.TODAY);
        TradeProperties props = TradePropertiesTest.shipped();
        depth = new DepthAnalyzer(new LeagueModel(projection, TradeFixtureLeague.SLOTS, props), props.depth());
    }

    @Test
    void eliteStartingRoomWithoutBackupsIsStrongNotThin() {
        PositionDepth wr = depth.depth(1, Position.WR);

        assertThat(wr.status()).isEqualTo(DepthStatus.STRONG);
        assertThat(wr.leagueRank()).isEqualTo(1);
        assertThat(wr.startableBackups()).isZero();
        assertThat(wr.roomValue()).isEqualTo(25_500);   // all three starting WRs count, FLEX included
        assertThat(wr.needScore()).isZero();
        assertThat(wr.weakestSlot()).isNull();
    }

    @Test
    void topRoomWithABackupIsDeep() {
        // 7,000 + 6,500 starting, the 4,500 RB takes FLEX, WR 4,000 on the bench: 13,500 + 0.5 x 4,000 = 15,500.
        PositionDepth wr = depth.depth(2, Position.WR);
        assertThat(wr.leagueRank()).isEqualTo(2);
        assertThat(wr.roomValue()).isEqualTo(15_500);
        assertThat(wr.status()).isEqualTo(DepthStatus.DEEP);
    }

    @Test
    void averageRoomWithoutBackupIsSolid() {
        assertThat(depth.depth(3, Position.WR).status()).isEqualTo(DepthStatus.SOLID);
    }

    @Test
    void weakBottomRoomIsThin() {
        // Medians: WR1 5,750 and WR2 5,250, so 2,000 / 1,500 is 7,500 short of 11,000 (68%).
        PositionDepth wr = depth.depth(6, Position.WR);
        assertThat(wr.status()).isEqualTo(DepthStatus.THIN);
        assertThat(wr.leagueRank()).isEqualTo(6);
        assertThat(wr.weakestSlot()).isNotNull();
        assertThat(wr.needScore()).isGreaterThan(0.5);
    }

    @Test
    void ranksEveryRoomOnceFromBestToWorst() {
        List<Integer> ranks = new ArrayList<>();
        for (int rosterId = 1; rosterId <= 6; rosterId++) {
            ranks.add(depth.depth(rosterId, Position.WR).leagueRank());
        }
        assertThat(ranks).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6);
    }
}
