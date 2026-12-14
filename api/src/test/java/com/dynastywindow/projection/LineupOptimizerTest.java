package com.dynastywindow.projection;

import static com.dynastywindow.domain.RosterSlot.BENCH;
import static com.dynastywindow.domain.RosterSlot.FLEX;
import static com.dynastywindow.domain.RosterSlot.QB;
import static com.dynastywindow.domain.RosterSlot.REC_FLEX;
import static com.dynastywindow.domain.RosterSlot.RB;
import static com.dynastywindow.domain.RosterSlot.SUPER_FLEX;
import static com.dynastywindow.domain.RosterSlot.TE;
import static com.dynastywindow.domain.RosterSlot.WR;
import static com.dynastywindow.domain.RosterSlot.WRRB_FLEX;
import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.projection.LineupOptimizer.Assignment;
import com.dynastywindow.projection.LineupOptimizer.Candidate;
import com.dynastywindow.projection.LineupOptimizer.Lineup;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Expected lineups below are worked out by hand from the listed values. */
class LineupOptimizerTest {

    private final LineupOptimizer optimizer = new LineupOptimizer();

    private static Candidate p(String id, Position position, double value) {
        return new Candidate(id, position, value);
    }

    private static List<String> ids(Lineup lineup) {
        return lineup.starters().stream().map(a -> a.player() == null ? "-" : a.player().id()).toList();
    }

    @Test
    void fillsStandardLineupWithBestEligiblePlayersAndFlexWithBestLeftover() {
        List<RosterSlot> slots = List.of(QB, RB, RB, WR, WR, TE, FLEX, BENCH, BENCH);
        List<Candidate> roster = List.of(
                p("qb1", Position.QB, 50), p("qb2", Position.QB, 30),
                p("rb1", Position.RB, 80), p("rb2", Position.RB, 60), p("rb3", Position.RB, 40),
                p("wr1", Position.WR, 90), p("wr2", Position.WR, 70), p("wr3", Position.WR, 45),
                p("te1", Position.TE, 20), p("te2", Position.TE, 10));

        Lineup lineup = optimizer.optimize(slots, roster);

        // FLEX goes to wr3 (45), ahead of rb3 (40) and te2 (10). Bench slots are not starting slots.
        assertThat(ids(lineup)).containsExactly("qb1", "rb1", "rb2", "wr1", "wr2", "te1", "wr3");
        assertThat(lineup.starters()).extracting(Assignment::slot).containsExactly(QB, RB, RB, WR, WR, TE, FLEX);
        assertThat(lineup.starterValue()).isEqualTo(50 + 80 + 60 + 90 + 70 + 20 + 45);
        assertThat(lineup.bench()).extracting(Candidate::id).containsExactly("rb3", "qb2", "te2");
        assertThat(lineup.benchValue()).isEqualTo(40 + 30 + 10);
    }

    @Test
    void superflexTakesSecondQuarterbackOnlyWhenHeIsWorthMore() {
        List<RosterSlot> slots = List.of(QB, RB, SUPER_FLEX);

        Lineup qbWins = optimizer.optimize(slots, List.of(
                p("qb1", Position.QB, 50), p("qb2", Position.QB, 30), p("rb1", Position.RB, 80), p("rb2", Position.RB, 25)));
        assertThat(ids(qbWins)).containsExactly("qb1", "rb1", "qb2");
        assertThat(qbWins.starterValue()).isEqualTo(160);

        Lineup rbWins = optimizer.optimize(slots, List.of(
                p("qb1", Position.QB, 50), p("qb2", Position.QB, 30), p("rb1", Position.RB, 80), p("rb2", Position.RB, 35)));
        assertThat(ids(rbWins)).containsExactly("qb1", "rb1", "rb2");
        assertThat(rbWins.starterValue()).isEqualTo(165);
    }

    @Test
    void rearrangesOverlappingFlexSlotsWhereSlotBySlotGreedyFails() {
        // Taking the WR (100) for the first slot that fits (WR/RB flex) would leave the RB nowhere to go and start
        // the TE instead: 100 + 80 = 180. The optimum moves the WR to the WR/TE flex: 100 + 90 = 190.
        Lineup lineup = optimizer.optimize(List.of(WRRB_FLEX, REC_FLEX), List.of(
                p("wr", Position.WR, 100), p("rb", Position.RB, 90), p("te", Position.TE, 80)));

        assertThat(ids(lineup)).containsExactly("rb", "wr");
        assertThat(lineup.starterValue()).isEqualTo(190);
        assertThat(lineup.bench()).extracting(Candidate::id).containsExactly("te");
    }

    @Test
    void leavesSlotEmptyWhenNobodyIsEligible() {
        Lineup lineup = optimizer.optimize(List.of(QB, TE, FLEX), List.of(
                p("qb", Position.QB, 50), p("k", Position.K, 0), p("qb2", Position.QB, 40)));

        assertThat(ids(lineup)).containsExactly("qb", "-", "-");
        assertThat(lineup.starterValue()).isEqualTo(50);
        assertThat(lineup.bench()).extracting(Candidate::id).containsExactly("qb2", "k");
    }

    @Test
    void putsPlayersInTheirNaturalSlotBeforeTheFlex() {
        // The best RB is listed in RB, not FLEX, even though FLEX comes first in this league's slot order.
        Lineup lineup = optimizer.optimize(List.of(FLEX, RB), List.of(
                p("rb1", Position.RB, 90), p("wr1", Position.WR, 50)));

        assertThat(ids(lineup)).containsExactly("wr1", "rb1");
    }
}
