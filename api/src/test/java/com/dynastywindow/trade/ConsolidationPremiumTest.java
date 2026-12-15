package com.dynastywindow.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The worked examples in {@link ConsolidationPremium}'s documentation, with the shipped 15% / 40% settings. */
class ConsolidationPremiumTest {

    private final ConsolidationPremium premium = new ConsolidationPremium(0.15, 0.40);

    @Test
    void starForTwoHalvesGetsTheFullPremium() {
        // gap (8,000 - 4,000) / 8,000 = 0.5 >= 0.4, so the full 15%: 1,200.
        ConsolidationPremium.Result r = premium.evaluate(List.of(8000), List.of(4000, 4000));

        assertThat(r.premium()).isEqualTo(1200);
        assertThat(r.premiumSide()).isEqualTo(1);
        assertThat(r.adjustedA()).isEqualTo(9200);
        assertThat(r.adjustedB()).isEqualTo(8000);
        assertThat(r.fairness()).isCloseTo(8000 / 9200.0, within(1e-9));
    }

    @Test
    void premiumScalesWithTheGapToTheNextBestPiece() {
        // gap 2,000 / 8,000 = 0.25, rate 0.15 x 0.25 / 0.4 = 0.09375, premium 750.
        ConsolidationPremium.Result r = premium.evaluate(List.of(6000, 2000), List.of(8000));

        assertThat(r.premium()).isEqualTo(750);
        assertThat(r.premiumSide()).isEqualTo(2);
        assertThat(r.adjustedB()).isEqualTo(8750);
        assertThat(r.fairness()).isCloseTo(8000 / 8750.0, within(1e-9));
    }

    @Test
    void evenSwapHasNoPremium() {
        ConsolidationPremium.Result r = premium.evaluate(List.of(5000), List.of(5000));

        assertThat(r.premium()).isZero();
        assertThat(r.premiumSide()).isZero();
        assertThat(r.fairness()).isEqualTo(1.0);
    }

    @Test
    void severalMidPiecesNeverEqualAStar() {
        // On raw sums 3 x 3,000 beats 8,000, but after the premium (gap 62.5%, full 1,200) the star side is ahead.
        ConsolidationPremium.Result r = premium.evaluate(List.of(8000), List.of(3000, 3000, 3000));

        assertThat(r.rawB()).isGreaterThan(r.rawA());
        assertThat(r.adjustedA()).isGreaterThan(r.adjustedB());
    }

    @Test
    void premiumCanMakeAnOverpayFair() {
        // 7,000 for 5,000 + 2,500: raw 7,000 vs 7,500 (93%); gap 2/7 = 0.286, rate 10.7%, premium 750: 7,750 vs 7,500.
        ConsolidationPremium.Result r = premium.evaluate(List.of(7000), List.of(5000, 2500));

        assertThat(r.premium()).isEqualTo(750);
        assertThat(r.fairness()).isCloseTo(7500 / 7750.0, within(1e-9));
    }
}
