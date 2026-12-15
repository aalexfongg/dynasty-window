package com.dynastywindow.trade;

import java.util.Collections;
import java.util.List;

/**
 * Trade fairness with a consolidation premium, so that several mid-level pieces don't "equal" one star.
 *
 * <p>Summing market values treats 4,000 + 4,000 as equal to 8,000, but managers don't: roster spots are limited and
 * only one player fills a starting slot, so the side getting the single best asset is getting more than the sum
 * says. The side holding the best asset in the deal is credited with a premium:
 *
 * <pre>
 *   gap     = (best asset - best asset on the other side) / best asset           (0 for an even swap, up to 1)
 *   rate    = maxPremium x min(1, gap / fullPremiumGap)
 *   premium = rate x best asset
 * </pre>
 *
 * With the defaults (15% max, full at a 40% gap): 8,000 for 4,000 + 4,000 gives the star's side +1,200 (9,200 vs
 * 8,000); 8,000 for 6,000 + 2,000 gives +750 (gap 25%, rate 9.4%); an even 1-for-1 gives nothing. Fairness is the
 * smaller adjusted side over the larger, so 1.0 is perfectly even.
 */
public final class ConsolidationPremium {

    private final double maxPremium;
    private final double fullPremiumGap;

    public ConsolidationPremium(double maxPremium, double fullPremiumGap) {
        this.maxPremium = maxPremium;
        this.fullPremiumGap = fullPremiumGap;
    }

    public ConsolidationPremium(TradeProperties.Fairness props) {
        this(props.maxPremium(), props.fullPremiumGap());
    }

    /**
     * @param premiumSide which side got the premium: 1 for side A, 2 for side B, 0 for none
     * @param fairness smaller adjusted total / larger adjusted total, in (0, 1]
     */
    public record Result(int rawA, int rawB, int premium, int premiumSide, double adjustedA, double adjustedB, double fairness) {}

    /** Evaluates the values one side sends ({@code sideA}) against what the other sends ({@code sideB}). */
    public Result evaluate(List<Integer> sideA, List<Integer> sideB) {
        int rawA = sideA.stream().mapToInt(Integer::intValue).sum();
        int rawB = sideB.stream().mapToInt(Integer::intValue).sum();
        int bestA = sideA.isEmpty() ? 0 : Collections.max(sideA);
        int bestB = sideB.isEmpty() ? 0 : Collections.max(sideB);
        int premium = 0;
        int premiumSide = 0;
        if (bestA != bestB) {
            int top = Math.max(bestA, bestB);
            int other = Math.min(bestA, bestB);
            double gap = (top - other) / (double) top;
            double rate = maxPremium * Math.min(1.0, gap / fullPremiumGap);
            premium = (int) Math.round(rate * top);
            premiumSide = bestA > bestB ? 1 : 2;
        }
        double adjA = rawA + (premiumSide == 1 ? premium : 0);
        double adjB = rawB + (premiumSide == 2 ? premium : 0);
        double max = Math.max(adjA, adjB);
        double fairness = max == 0 ? 1.0 : Math.min(adjA, adjB) / max;
        return new Result(rawA, rawB, premium, premium == 0 ? 0 : premiumSide, adjA, adjB, fairness);
    }
}
