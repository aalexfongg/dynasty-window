package com.dynastywindow.trade;

import com.dynastywindow.domain.WindowTier;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Tuning knobs for the trade engine, bound from {@code trades.yml}. See that file for what each one does.
 *
 * @param windowWeights per window tier, how much this season and the next two count toward window-weighted strength
 * @param minGainPct both teams must gain at least this much window-weighted strength (percent) for a suggestion
 */
@ConfigurationProperties("trades")
public record TradeProperties(
        Map<WindowTier, List<Double>> windowWeights,
        Depth depth,
        Fairness fairness,
        double minGainPct,
        WindowFit windowFit,
        Profile profile,
        ScoreWeights scoreWeights,
        Search search) {

    public TradeProperties {
        Objects.requireNonNull(windowWeights, "trades.window-weights is required");
        Map<WindowTier, List<Double>> copy = new EnumMap<>(WindowTier.class);
        for (WindowTier tier : WindowTier.values()) {
            List<Double> w = windowWeights.get(tier);
            if (w == null || w.size() != 3) {
                throw new IllegalArgumentException("trades.window-weights." + tier.name().toLowerCase() + " needs 3 weights");
            }
            double sum = w.stream().mapToDouble(Double::doubleValue).sum();
            if (Math.abs(sum - 1.0) > 1e-6 || w.stream().anyMatch(x -> x < 0)) {
                throw new IllegalArgumentException("trades.window-weights." + tier.name().toLowerCase()
                        + " must be non-negative and sum to 1, was " + w);
            }
            copy.put(tier, List.copyOf(w));
        }
        windowWeights = Map.copyOf(copy);
        Objects.requireNonNull(depth, "trades.depth is required");
        Objects.requireNonNull(fairness, "trades.fairness is required");
        Objects.requireNonNull(windowFit, "trades.window-fit is required");
        Objects.requireNonNull(profile, "trades.profile is required");
        Objects.requireNonNull(scoreWeights, "trades.score-weights is required");
        Objects.requireNonNull(search, "trades.search is required");
        if (minGainPct < 0) {
            throw new IllegalArgumentException("trades.min-gain-pct must be >= 0");
        }
    }

    public List<Double> weights(WindowTier tier) {
        return windowWeights.get(tier);
    }

    /**
     * @param strongTop a room ranked in the top {@code strongTop} of the league is strong (and never thin)
     * @param thinBottom only a room ranked outside the top {@code thinBottom} of the league can be thin
     * @param backupWeight how much the two best startable backups add to a room's value for ranking
     */
    public record Depth(double startableFraction, double needShortfall, int deepBackups, int minBackupsKept,
            double strongTop, double thinBottom, double backupWeight) {
        public Depth {
            fraction("depth.startable-fraction", startableFraction);
            fraction("depth.need-shortfall", needShortfall);
            fraction("depth.strong-top", strongTop);
            fraction("depth.thin-bottom", thinBottom);
            fraction("depth.backup-weight", backupWeight);
            if (deepBackups < 1 || minBackupsKept < 0) {
                throw new IllegalArgumentException("trades.depth.deep-backups must be >= 1 and min-backups-kept >= 0");
            }
        }
    }

    /**
     * @param waiver the waiver credit for the side of an uneven trade that frees roster spots; on by default
     */
    public record Fairness(double minFairness, double maxPremium, double fullPremiumGap, Waiver waiver) {
        public Fairness {
            fraction("fairness.min-fairness", minFairness);
            fraction("fairness.max-premium", maxPremium);
            if (fullPremiumGap <= 0 || fullPremiumGap > 1) {
                throw new IllegalArgumentException("trades.fairness.full-premium-gap must be in (0, 1]");
            }
            if (waiver == null) {
                waiver = Waiver.DEFAULT;
            }
        }
    }

    /**
     * @param poolSize an open roster spot is worth the mean value of this many of the league's best free agents
     */
    public record Waiver(boolean enabled, int poolSize) {
        static final Waiver DEFAULT = new Waiver(true, 3);

        public Waiver {
            if (poolSize < 1) {
                throw new IllegalArgumentException("trades.fairness.waiver.pool-size must be >= 1");
            }
        }
    }

    public record WindowFit(double youngAge, double veteranAge, double weight) {
        public WindowFit {
            if (youngAge >= veteranAge) {
                throw new IllegalArgumentException("trades.window-fit.young-age must be below veteran-age");
            }
        }
    }

    public record Profile(int maxSeasons, int minEvents, double activityWeight, double pickWeight,
            double positionWeight, double ageWeight, double maxNudge) {
        public Profile {
            if (maxSeasons < 1 || minEvents < 1) {
                throw new IllegalArgumentException("trades.profile.max-seasons and min-events must be >= 1");
            }
        }
    }

    /**
     * @param acceptanceCap the partner's acceptance counts up to this many points; beyond it they're already sold
     */
    public record ScoreWeights(double mine, double partner, double fairness, double fit, double acceptanceCap) {
        public ScoreWeights {
            if (acceptanceCap <= 0) {
                throw new IllegalArgumentException("trades.score-weights.acceptance-cap must be positive");
            }
        }
    }

    public record Search(int maxPlayersPerSide, int maxPicksPerSide, int minAssetValue, double minSecondAsset,
            int maxPerPartner, int maxResults) {
        public Search {
            fraction("search.min-second-asset", minSecondAsset);
            if (maxPlayersPerSide < 1 || maxPerPartner < 1 || maxResults < 1 || maxPicksPerSide < 0) {
                throw new IllegalArgumentException("trades.search sizes must be positive");
            }
        }
    }

    private static void fraction(String name, double value) {
        if (value < 0 || value > 1) {
            throw new IllegalArgumentException("trades." + name + " must be between 0 and 1, was " + value);
        }
    }
}
