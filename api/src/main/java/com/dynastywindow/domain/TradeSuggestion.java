package com.dynastywindow.domain;

import java.util.List;

/**
 * A suggested trade between the user's team and one league-mate, with why it helps both sides.
 *
 * @param shape "1-for-1", "2-for-1", "1-for-2" or "2-for-2", counted from the user's side (give-for-get)
 * @param give what the user sends
 * @param get what the user receives
 * @param mine the user's window-weighted strength before and after
 * @param partner the partner's window-weighted strength before and after
 * @param fairness market values of both sides with the consolidation premium
 * @param partnerWindowFit -1 to 1: how well what the partner receives suits their window (picks and youth for a
 *     rebuilder, proven veterans for a contender)
 * @param profileNudge acceptance points added or removed by the partner's trade history
 * @param acceptance partner gain % + window fit + profile nudge: a stand-in for how likely they are to say yes
 * @param score the overall ranking score
 * @param reasons short plain-English reasons, most important first
 */
public record TradeSuggestion(
        String id,
        int partnerRosterId,
        String partnerTeamName,
        String partnerOwnerName,
        WindowTier partnerTier,
        String shape,
        List<TradeAsset> give,
        List<TradeAsset> get,
        List<Position> positions,
        Impact mine,
        Impact partner,
        Fairness fairness,
        double partnerWindowFit,
        double profileNudge,
        double acceptance,
        double score,
        List<String> reasons) {

    public TradeSuggestion {
        give = List.copyOf(give);
        get = List.copyOf(get);
        positions = List.copyOf(positions);
        reasons = List.copyOf(reasons);
    }

    /**
     * @param perSeasonChange change in strength for each projected season, current first
     */
    public record Impact(int before, int after, double changePct, List<Integer> perSeasonChange) {
        public Impact {
            perSeasonChange = List.copyOf(perSeasonChange);
        }
    }

    /**
     * @param giveValue market value the user sends
     * @param getValue market value the user receives
     * @param premium consolidation premium credited to the side that sends the best asset in the deal
     * @param bestAssetTo who receives the best asset, and so pays the premium: "you", "partner", or null for none
     * @param waiverCredit value credited to the side that receives fewer players, for the roster spots it frees
     * @param rosterSpots how many more players one side receives than the other
     * @param spotsFreedBy who receives fewer players and so frees the spots: "you", "partner", or null for none
     * @param waiverValue what one open roster spot is worth in this league (its best free agents' market value)
     * @param ratio smaller adjusted side over the larger, 1.0 is even
     */
    public record Fairness(int giveValue, int getValue, int premium, String bestAssetTo, int waiverCredit,
            int rosterSpots, String spotsFreedBy, int waiverValue, double ratio) {}
}
