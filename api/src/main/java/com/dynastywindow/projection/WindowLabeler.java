package com.dynastywindow.projection;

import com.dynastywindow.domain.WindowLabel;
import com.dynastywindow.domain.WindowTier;
import com.dynastywindow.domain.WindowTrend;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns projected ranks into a window label such as "Contender (closing window)".
 *
 * <p>The tier comes from this season's rank against thresholds expressed as fractions of the league, and the trend
 * from how far the rank moves between the first and last projected seasons. Using ranks rather than raw strength
 * keeps the labels meaningful whatever the scoring format or value scale.
 */
public final class WindowLabeler {

    private final ProjectorProperties.Labels thresholds;

    public WindowLabeler(ProjectorProperties.Labels thresholds) {
        this.thresholds = thresholds;
    }

    /** Facts about one team used to explain its label. */
    public record Facts(
            List<Integer> seasons,
            List<Integer> ranks,
            int teams,
            Double averageStarterAge,
            int starterAgeRankOldest,
            int pickCount,
            int pickValue,
            int pickValueRank) {}

    public WindowTier tier(int rank, int teams) {
        if (rank <= cutoff(thresholds.contenderTop(), teams)) {
            return WindowTier.CONTENDER;
        }
        if (rank <= cutoff(thresholds.fringeTop(), teams)) {
            return WindowTier.FRINGE;
        }
        if (rank <= cutoff(thresholds.retoolTop(), teams)) {
            return WindowTier.RETOOL;
        }
        return WindowTier.REBUILD;
    }

    /** Positive rank change means the team gets worse (a higher rank number). */
    public WindowTrend trend(int firstRank, int lastRank, int teams) {
        int shift = Math.max(1, (int) Math.round(thresholds.trendShift() * teams));
        int change = lastRank - firstRank;
        if (change >= shift) {
            return WindowTrend.FALLING;
        }
        if (change <= -shift) {
            return WindowTrend.RISING;
        }
        return WindowTrend.STEADY;
    }

    public WindowLabel label(Facts facts) {
        int first = facts.ranks().getFirst();
        int last = facts.ranks().getLast();
        WindowTier tier = tier(first, facts.teams());
        WindowTrend trend = trend(first, last, facts.teams());
        return new WindowLabel(tier, trend, WindowLabel.display(tier, trend), reasons(facts, tier, trend));
    }

    private List<String> reasons(Facts f, WindowTier tier, WindowTrend trend) {
        List<String> reasons = new ArrayList<>();
        int first = f.ranks().getFirst();
        int last = f.ranks().getLast();
        int lastSeason = f.seasons().getLast();
        reasons.add("Projected %s of %d in %d, which is %s range.".formatted(
                ordinal(first), f.teams(), f.seasons().getFirst(), tierPhrase(tier)));
        reasons.add(switch (trend) {
            case FALLING -> "Drops to %s by %d (%d spots).".formatted(ordinal(last), lastSeason, last - first);
            case RISING -> "Climbs to %s by %d (%d spots).".formatted(ordinal(last), lastSeason, first - last);
            case STEADY -> last == first
                    ? "Holds at %s through %d.".formatted(ordinal(first), lastSeason)
                    : "Stays close, at %s by %d.".formatted(ordinal(last), lastSeason);
        });
        // Age and draft capital are only mentioned when they stand out (top or bottom quarter of the league).
        int notable = Math.max(1, f.teams() / 4);
        if (f.averageStarterAge() != null
                && (f.starterAgeRankOldest() <= notable || f.starterAgeRankOldest() > f.teams() - notable)) {
            reasons.add("Starters average %.1f years old, the %s in the league.".formatted(
                    f.averageStarterAge(), ageRankPhrase(f.starterAgeRankOldest(), f.teams())));
        }
        if (f.pickCount() > 0 && f.pickValueRank() <= notable) {
            reasons.add("Holds %d upcoming picks, the %s draft capital in the league.".formatted(
                    f.pickCount(), f.pickValueRank() == 1 ? "most" : ordinal(f.pickValueRank()) + " most"));
        }
        return reasons;
    }

    private static String tierPhrase(WindowTier tier) {
        return switch (tier) {
            case CONTENDER -> "contender";
            case FRINGE -> "fringe playoff";
            case RETOOL -> "retool";
            case REBUILD -> "rebuild";
        };
    }

    private static String ageRankPhrase(int oldestRank, int teams) {
        if (oldestRank == 1) {
            return "oldest";
        }
        if (oldestRank == teams) {
            return "youngest";
        }
        if (oldestRank <= teams / 2) {
            return ordinal(oldestRank) + " oldest";
        }
        int youngestRank = teams - oldestRank + 1;
        return ordinal(youngestRank) + " youngest";
    }

    private static int cutoff(double fraction, int teams) {
        return (int) Math.round(fraction * teams);
    }

    static String ordinal(int n) {
        return PickValuer.ordinal(n);
    }
}
