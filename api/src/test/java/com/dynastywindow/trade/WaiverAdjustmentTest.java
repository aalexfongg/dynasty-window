package com.dynastywindow.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Hand-checked examples for {@link WaiverAdjustment}, with a league waiver value of 600. */
class WaiverAdjustmentTest {

    private final WaiverAdjustment waiver = new WaiverAdjustment(true);

    @Test
    void twoForOneCreditsTheSideSendingOnePlayer() {
        // Side B sends 2 players, so whoever receives them cuts one; side A frees a spot. The lesser player (2,000)
        // is worth more than a free agent, so the credit is the full 600.
        WaiverAdjustment.Result r = waiver.evaluate(List.of(8000), List.of(6000, 2000), 600);

        assertThat(r).isEqualTo(new WaiverAdjustment.Result(600, 1, 1));
    }

    @Test
    void threeForOneCreditsTwoSpots() {
        // Two extra spots: the two least valuable of 5,000 / 2,500 / 1,000 are 1,000 and 2,500, each capped at 600.
        WaiverAdjustment.Result r = waiver.evaluate(List.of(5000, 2500, 1000), List.of(9000), 600);

        assertThat(r).isEqualTo(new WaiverAdjustment.Result(1200, 2, 2));
    }

    @Test
    void creditIsCappedAtTheThrowInsOwnValue() {
        // A 250 throw-in would simply be cut, so it can cost its sender at most its own value, not the full 600.
        WaiverAdjustment.Result r = waiver.evaluate(List.of(7000, 250), List.of(7000), 600);

        assertThat(r).isEqualTo(new WaiverAdjustment.Result(250, 2, 1));
    }

    @Test
    void evenPlayerCountsNeedNoCredit() {
        assertThat(waiver.evaluate(List.of(4000, 4000), List.of(7000, 1000), 600).credit()).isZero();
        assertThat(waiver.evaluate(List.of(5000), List.of(5000), 600).credit()).isZero();
    }

    @Test
    void picksDontTakeRosterSpots() {
        // A player + pick for one player is 1 player each way: no spots change hands. TradeFairness passes only
        // players here; this is the shape it sees.
        assertThat(waiver.evaluate(List.of(5000), List.of(4000), 600).credit()).isZero();
    }

    @Test
    void offOrBareWaiverWireMeansNoCredit() {
        assertThat(new WaiverAdjustment(false).evaluate(List.of(8000), List.of(4000, 4000), 600).credit()).isZero();
        assertThat(waiver.evaluate(List.of(8000), List.of(4000, 4000), 0).credit()).isZero();
    }

    @Test
    void waiverValueIsTheMeanOfTheBestUnrosteredPlayers() {
        List<PlayerValue> values = List.of(
                value("rostered", Position.RB, 9000),
                value("fa1", Position.WR, 900),
                value("fa2", Position.RB, 700),
                value("fa3", Position.TE, 500),
                value("fa4", Position.QB, 100),
                value("kicker", Position.K, 5000));

        // Best three free agents (the rostered RB and the kicker don't count): (900 + 700 + 500) / 3 = 700.
        assertThat(WaiverAdjustment.waiverValue(values, Set.of("rostered"), 3)).isEqualTo(700);
        assertThat(WaiverAdjustment.waiverValue(values, Set.of("rostered"), 1)).isEqualTo(900);
        assertThat(WaiverAdjustment.waiverValue(List.of(value("rostered", Position.RB, 9000)), Set.of("rostered"), 3)).isZero();
    }

    private static PlayerValue value(String id, Position position, int value) {
        return new PlayerValue(id, id, position, value, value, 0, 0, 0);
    }
}
