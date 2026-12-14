package com.dynastywindow.projection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.Map;
import org.junit.jupiter.api.Test;

class AgeCurveTest {

    private static final AgeCurve RB = new AgeCurve(Map.of(23.0, 1.0, 26.0, 1.0, 27.0, 0.85, 28.0, 0.70));
    private static final AgeCurve WR = new AgeCurve(Map.of(22.0, 0.90, 23.0, 0.95, 25.0, 1.0));

    @Test
    void interpolatesBetweenPointsAndClampsOutsideThem() {
        assertThat(RB.level(26)).isEqualTo(1.0);
        assertThat(RB.level(27.5)).isCloseTo(0.775, within(1e-9));
        assertThat(RB.level(19)).isEqualTo(1.0);
        assertThat(RB.level(40)).isEqualTo(0.70);
    }

    @Test
    void projectsDeclineAsRatioOfLevels() {
        // A 26-year-old RB two seasons out: level(28) / level(26) = 0.70 / 1.0.
        assertThat(RB.multiplier(26.0, 2)).isCloseTo(0.70, within(1e-9));
        // A 25.5-year-old RB one season out: level(26.5) / level(25.5) = 0.925 / 1.0.
        assertThat(RB.multiplier(25.5, 1)).isCloseTo(0.925, within(1e-9));
        // Already declining: from 27 (0.85) to 28 (0.70).
        assertThat(RB.multiplier(27.0, 1)).isCloseTo(0.70 / 0.85, within(1e-9));
    }

    @Test
    void projectsGrowthForYoungPlayers() {
        // A 22-year-old WR two seasons out: level(24) / level(22) = 0.975 / 0.90.
        assertThat(WR.multiplier(22.0, 2)).isCloseTo(0.975 / 0.90, within(1e-9));
    }

    @Test
    void unknownAgeOrCurrentSeasonKeepsValue() {
        assertThat(RB.multiplier(null, 2)).isEqualTo(1.0);
        assertThat(RB.multiplier(30.0, 0)).isEqualTo(1.0);
        assertThat(AgeCurve.FLAT.multiplier(35.0, 2)).isEqualTo(1.0);
    }

    @Test
    void rejectsEmptyOrNonPositiveCurves() {
        assertThatThrownBy(() -> new AgeCurve(Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgeCurve(Map.of(25.0, 0.0))).isInstanceOf(IllegalArgumentException.class);
    }
}
