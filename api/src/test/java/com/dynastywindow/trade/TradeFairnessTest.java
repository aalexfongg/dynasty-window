package com.dynastywindow.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.TradeAsset;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The consolidation premium and the waiver credit together, with the shipped 15% / 40% premium and a 600 waiver
 * value. Each expected number is worked out in the comment above it.
 */
class TradeFairnessTest {

    private final TradeFairness fairness = new TradeFairness(new ConsolidationPremium(0.15, 0.40), new WaiverAdjustment(true));

    @Test
    void starForTwoHalvesEarnsThePremiumAndTheWaiverCredit() {
        // Premium: gap 50% >= 40%, so 15% x 8,000 = 1,200. Waiver: one extra spot, min(600, 4,000) = 600.
        // Side A: 8,000 + 1,200 + 600 = 9,800 against 8,000.
        TradeFairness.Result r = fairness.evaluate(List.of(player(8000)), List.of(player(4000), player(4000)), 600);

        assertThat(r.premium().premium()).isEqualTo(1200);
        assertThat(r.waiver()).isEqualTo(new WaiverAdjustment.Result(600, 1, 1));
        assertThat(r.adjustedA()).isEqualTo(9800);
        assertThat(r.adjustedB()).isEqualTo(8000);
        assertThat(r.fairness()).isCloseTo(8000 / 9800.0, within(1e-9));
    }

    @Test
    void waiverCreditCanGoToTheSideWithoutTheStar() {
        // Side A sends 7,000 + 1,500 for side B's 8,000. Premium: gap 1,000 / 8,000 = 12.5%, rate 0.15 x 0.125 / 0.4
        // = 4.6875%, so 375 to side B. Waiver: side B sends one player for two, so it also frees a spot: +600 to B.
        // 8,500 against 8,000 + 375 + 600 = 8,975.
        TradeFairness.Result r = fairness.evaluate(List.of(player(7000), player(1500)), List.of(player(8000)), 600);

        assertThat(r.premium().premium()).isEqualTo(375);
        assertThat(r.waiver().side()).isEqualTo(2);
        assertThat(r.adjustedB()).isEqualTo(8975);
        assertThat(r.fairness()).isCloseTo(8500 / 8975.0, within(1e-9));
    }

    @Test
    void aPickSweetenerTakesNoRosterSpot() {
        // 1 player + 1 pick for 1 player: each side receives one player, so no waiver credit; only the premium.
        TradeFairness.Result r = fairness.evaluate(List.of(player(6000), pick(2000)), List.of(player(8000)), 600);

        assertThat(r.waiver().credit()).isZero();
        assertThat(r.adjustedB()).isEqualTo(8000 + r.premium().premium());
    }

    @Test
    void evenOneForOneIsUntouched() {
        TradeFairness.Result r = fairness.evaluate(List.of(player(5000)), List.of(player(5000)), 600);

        assertThat(r.fairness()).isEqualTo(1.0);
        assertThat(r.premium().premium()).isZero();
        assertThat(r.waiver().credit()).isZero();
    }

    @Test
    void reasonNamesBothAdjustments() {
        TradeFairness.Result r = fairness.evaluate(List.of(player(8000)), List.of(player(4000), player(4000)), 600);

        // Side A is what the user sends, so the partner gets the star and frees the spot.
        assertThat(TradeFinder.fairnessReason(r)).isEqualTo("They get the best asset in the deal, worth a 1,200 "
                + "consolidation premium, and they free a roster spot for a waiver pickup, worth 600; adjusted values are within 18%.");
    }

    @Test
    void reasonForAWaiverCreditAlone() {
        // Equal best assets, so no premium. Side B sends one player for two and frees a spot: 6,000 against 5,600.
        TradeFairness.Result r = fairness.evaluate(List.of(player(5000), player(1000)), List.of(player(5000)), 600);

        assertThat(r.premium().premium()).isZero();
        assertThat(TradeFinder.fairnessReason(r))
                .isEqualTo("You free a roster spot for a waiver pickup, worth 600; adjusted values are within 7%.");
    }

    private static int counter;

    private static LeagueModel.Asset player(int value) {
        String id = "p" + (++counter);
        return new LeagueModel.Asset(new TradeAsset(TradeAsset.Kind.PLAYER, id, id, Position.WR, "FA", 25.0, value), 9,
                Position.WR, 25.0, new int[] {value, value, value}, 0);
    }

    private static LeagueModel.Asset pick(int value) {
        String id = "pick:2027:1:" + (++counter);
        return new LeagueModel.Asset(new TradeAsset(TradeAsset.Kind.PICK, id, "2027 1st", null, null, null, value), 9,
                null, null, new int[] {0, value, value}, 2027);
    }
}
