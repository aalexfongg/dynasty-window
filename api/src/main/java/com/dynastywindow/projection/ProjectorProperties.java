package com.dynastywindow.projection;

import com.dynastywindow.domain.Position;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Tuning knobs for the window projector, bound from {@code projector.yml}.
 *
 * @param benchWeight how much a bench player counts relative to a starter (0..1)
 * @param pickWeight how much a draft pick's market value counts once its draft has happened (0..1)
 * @param redraftWeight how much the value source's redraft (this season only) value counts in the current season's
 *     projection, blended with the dynasty value (0 = dynasty only, 1 = redraft only); see {@link RedraftBlend}
 * @param ageCurves per position, age to relative value level (peak = 1.0); see {@link AgeCurve}
 */
@ConfigurationProperties("projector")
public record ProjectorProperties(
        double benchWeight,
        double pickWeight,
        double redraftWeight,
        Map<Position, Map<Double, Double>> ageCurves,
        Labels labels) {

    public ProjectorProperties {
        requireFraction("bench-weight", benchWeight);
        requireFraction("pick-weight", pickWeight);
        requireFraction("redraft-weight", redraftWeight);
        ageCurves = ageCurves == null ? Map.of() : Map.copyOf(ageCurves);
        Objects.requireNonNull(labels, "projector.labels is required");
    }

    /**
     * Rank thresholds as fractions of the league size, so they work for any team count. With 12 teams and the
     * defaults, ranks 1-4 are Contender, 5-6 Fringe, 7-9 Retool and 10-12 Rebuild.
     *
     * @param contenderTop a team ranked in the top {@code contenderTop} of the league is a Contender
     * @param fringeTop ... otherwise in the top {@code fringeTop}, Fringe
     * @param retoolTop ... otherwise in the top {@code retoolTop}, Retool; everyone else is Rebuild
     * @param trendShift a rank change of at least this fraction of the league between the first and last projected
     *     seasons counts as rising or falling (0.25 of 12 teams = 3 spots)
     */
    public record Labels(double contenderTop, double fringeTop, double retoolTop, double trendShift) {
        public Labels {
            requireFraction("labels.contender-top", contenderTop);
            requireFraction("labels.fringe-top", fringeTop);
            requireFraction("labels.retool-top", retoolTop);
            requireFraction("labels.trend-shift", trendShift);
            if (!(contenderTop <= fringeTop && fringeTop <= retoolTop)) {
                throw new IllegalArgumentException("projector.labels thresholds must satisfy contender-top <= fringe-top <= retool-top");
            }
        }
    }

    private static void requireFraction(String name, double value) {
        if (value < 0 || value > 1) {
            throw new IllegalArgumentException("projector." + name + " must be between 0 and 1, was " + value);
        }
    }
}
