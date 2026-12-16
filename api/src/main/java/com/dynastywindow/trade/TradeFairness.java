package com.dynastywindow.trade;

import java.util.List;

/**
 * How even a trade is: summed market values, plus the {@link ConsolidationPremium} for the side holding the best
 * asset and the {@link WaiverAdjustment} for the side that frees roster spots.
 *
 * <p>The two adjustments answer different questions and stack. The premium is about concentration (one 8,000 star
 * starts every week; two 4,000s don't add up to that), and it applies to a 2-for-2 as much as a 2-for-1. The waiver
 * credit is about roster spots: it applies only when one side receives more players, and it's small, because it's
 * capped at what a free agent is worth.
 */
final class TradeFairness {

    private final ConsolidationPremium premium;
    private final WaiverAdjustment waiver;

    TradeFairness(ConsolidationPremium premium, WaiverAdjustment waiver) {
        this.premium = premium;
        this.waiver = waiver;
    }

    TradeFairness(TradeProperties.Fairness props) {
        this(new ConsolidationPremium(props), new WaiverAdjustment(props.waiver()));
    }

    /**
     * @param premium the consolidation premium and which side got it
     * @param waiver the waiver credit and which side got it
     * @param adjustedA side A's value with every adjustment it earned
     * @param fairness smaller adjusted total over the larger, in (0, 1]
     */
    record Result(int rawA, int rawB, ConsolidationPremium.Result premium, WaiverAdjustment.Result waiver,
            double adjustedA, double adjustedB, double fairness) {}

    /**
     * @param sideA what one side sends
     * @param sideB what the other side sends
     * @param waiverValue what an open roster spot is worth in this league
     */
    Result evaluate(List<LeagueModel.Asset> sideA, List<LeagueModel.Asset> sideB, int waiverValue) {
        ConsolidationPremium.Result p = premium.evaluate(values(sideA), values(sideB));
        WaiverAdjustment.Result w = waiver.evaluate(playerValues(sideA), playerValues(sideB), waiverValue);
        double adjA = p.adjustedA() + (w.side() == 1 ? w.credit() : 0);
        double adjB = p.adjustedB() + (w.side() == 2 ? w.credit() : 0);
        double max = Math.max(adjA, adjB);
        double fairness = max == 0 ? 1.0 : Math.min(adjA, adjB) / max;
        return new Result(p.rawA(), p.rawB(), p, w, adjA, adjB, fairness);
    }

    private static List<Integer> values(List<LeagueModel.Asset> side) {
        return side.stream().map(LeagueModel.Asset::market).toList();
    }

    private static List<Integer> playerValues(List<LeagueModel.Asset> side) {
        return side.stream().filter(a -> !a.isPick()).map(LeagueModel.Asset::market).toList();
    }
}
