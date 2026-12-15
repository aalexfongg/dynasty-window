package com.dynastywindow.projection;

import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.domain.ValuedPick;
import java.util.Map;

/**
 * Prices owned draft picks with the value source's generic pick values ("2027 1st (Early)").
 *
 * <p>A pick's slot depends on how its original team finishes, so for the next draft the tier comes from that
 * team's projected rank this season: the weakest third of the league picks Early, the strongest third Late. Drafts
 * further out are priced at the untiered market value, since a team's finish two years away is mostly noise (and
 * FantasyCalc only lists tiers for the next draft anyway).
 */
public final class PickValuer {

    /**
     * Tier for the pick a team owns in the next draft, from its rank this season (1 = strongest).
     * The strongest team picks last.
     */
    public static PickTier tierForRank(int rank, int teams) {
        int slot = teams - rank + 1;
        return PickTier.forSlot(slot, teams);
    }

    /**
     * @param tierByOriginalRoster estimated tier of each roster's own pick in {@code nextDraftSeason}
     */
    public ValuedPick value(DraftPick pick, int nextDraftSeason, Map<Integer, PickTier> tierByOriginalRoster, ValueSnapshot values) {
        PickTier tier = pick.season() == nextDraftSeason
                ? tierByOriginalRoster.getOrDefault(pick.originalRosterId(), PickTier.UNKNOWN)
                : PickTier.UNKNOWN;
        int value = values.pick(pick.season(), pick.round(), tier).map(PickValue::value).orElse(0);
        return new ValuedPick(pick.season(), pick.round(), pick.originalRosterId(), tier, value, label(pick, tier));
    }

    static String label(DraftPick pick, PickTier tier) {
        String base = pick.season() + " " + ordinal(pick.round());
        return switch (tier) {
            case EARLY -> base + " (Early)";
            case MID -> base + " (Mid)";
            case LATE -> base + " (Late)";
            case UNKNOWN -> base;
        };
    }

    public static String ordinal(int n) {
        int mod100 = n % 100;
        String suffix = (mod100 >= 11 && mod100 <= 13) ? "th" : switch (n % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
        return n + suffix;
    }
}
