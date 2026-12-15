package com.dynastywindow.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.ManagerProfile;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.Trade;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ManagerProfilerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
    private final PlayerCatalog catalog = new PlayerCatalog(Map.of(
            "rb_old", new Player("rb_old", "Old RB", Position.RB, "FA", LocalDate.of(1997, 6, 1), null, 7, "Active"),
            "wr_young", new Player("wr_young", "Young WR", Position.WR, "FA", LocalDate.of(2003, 6, 1), null, 1, "Active"),
            "qb", new Player("qb", "QB", Position.QB, "FA", null, 30, 8, "Active"),
            "rb2", new Player("rb2", "RB Two", Position.RB, "FA", LocalDate.of(1999, 6, 1), null, 4, "Active")));

    private static Trade trade(String id, String date, Map<String, Integer> received, Map<String, Integer> sent,
            List<Trade.MovedPick> picks) {
        return new Trade(id, 1, Instant.parse(date + "T12:00:00Z"), List.of(1, 2), received, sent, picks);
    }

    @Test
    void attributesTradesToTheOwnerThatSeasonAndFollowsThemAcrossRosters() {
        // 2025: user A owns roster 1, user B roster 2. A sends an old RB for a young WR and B's 1st.
        // 2026: A moves to roster 2 and newcomer C takes over roster 1 (an orphan takeover). A buys an RB and a 2nd.
        var history = List.of(
                new ManagerProfiler.SeasonHistory(2025, Map.of(1, "A", 2, "B"), List.of(
                        trade("t1", "2025-08-01", Map.of("wr_young", 1, "rb_old", 2), Map.of("rb_old", 1, "wr_young", 2),
                                List.of(new Trade.MovedPick(2026, 1, 2, 2, 1))))),
                new ManagerProfiler.SeasonHistory(2026, Map.of(1, "C", 2, "A"), List.of(
                        trade("t2", "2026-09-01", Map.of("rb2", 2, "qb", 1), Map.of("qb", 2, "rb2", 1),
                                List.of(new Trade.MovedPick(2027, 2, 1, 1, 2))))));

        Map<String, ManagerProfile> profiles = new ManagerProfiler(2).profiles(history, catalog, TODAY);

        ManagerProfile a = profiles.get("A");
        assertThat(a.seasons()).isEqualTo(2);
        assertThat(a.trades()).isEqualTo(2);
        assertThat(a.tradesPerSeason()).isEqualTo(1.0);
        assertThat(a.picksAcquired()).isEqualTo(2);
        assertThat(a.picksSent()).isZero();
        assertThat(a.positionsAcquired()).containsEntry(Position.WR, 1).containsEntry(Position.RB, 1);
        assertThat(a.positionsSent()).containsEntry(Position.RB, 1).containsEntry(Position.QB, 1);
        // Ages at the time of each trade: WR 22.2 (2025-08), RB Two 27.3 (2026-09) -> 24.7 in.
        assertThat(a.averageAgeAcquired()).isEqualTo(24.7);
        assertThat(a.highlights()).contains("Made 2 trades in 2 seasons.", "Traded for picks twice.");

        ManagerProfile c = profiles.get("C");
        assertThat(c.seasons()).isEqualTo(1);
        assertThat(c.trades()).isEqualTo(1);   // only the 2026 trade; roster 1's 2025 trade was A's
        assertThat(profiles.get("B").trades()).isEqualTo(1);
    }

    @Test
    void managersWithoutTradesStillGetAProfile() {
        var history = List.of(new ManagerProfiler.SeasonHistory(2025, Map.of(1, "A"), List.of()),
                new ManagerProfiler.SeasonHistory(2026, Map.of(1, "A"), List.of()));

        ManagerProfile a = new ManagerProfiler(2).profiles(history, catalog, TODAY).get("A");

        assertThat(a.trades()).isZero();
        assertThat(a.highlights()).containsExactly("No trades in 2 seasons of league history.");
        assertThat(ManagerProfiler.leagueAverageRate(Map.of("A", a))).isZero();
    }

    @Test
    void ageFallsBackToTodaysAgeMinusTheYearsSince() {
        Player noBirthday = new Player("x", "X", Position.QB, "FA", null, 30, 8, "Active");
        Double age = ManagerProfiler.ageAt(noBirthday, TODAY.minusYears(2), TODAY);
        assertThat(age).isBetween(27.9, 28.1);
    }
}
