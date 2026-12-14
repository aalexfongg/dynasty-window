package com.dynastywindow.projection;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.WindowLabel;
import com.dynastywindow.domain.WindowTier;
import com.dynastywindow.domain.WindowTrend;
import java.util.List;
import org.junit.jupiter.api.Test;

class WindowLabelerTest {

    /** The defaults in projector.yml. */
    private final WindowLabeler labeler = new WindowLabeler(new ProjectorProperties.Labels(0.33, 0.50, 0.75, 0.25));

    private static final List<Integer> SEASONS = List.of(2026, 2027, 2028);

    @Test
    void tiersFollowRankThresholdsForTwelveTeams() {
        // 0.33 x 12 rounds to 4, 0.5 x 12 = 6, 0.75 x 12 = 9.
        assertThat(List.of(1, 4, 5, 6, 7, 9, 10, 12).stream().map(r -> labeler.tier(r, 12))).containsExactly(
                WindowTier.CONTENDER, WindowTier.CONTENDER, WindowTier.FRINGE, WindowTier.FRINGE,
                WindowTier.RETOOL, WindowTier.RETOOL, WindowTier.REBUILD, WindowTier.REBUILD);
    }

    @Test
    void tiersScaleWithLeagueSize() {
        // 10 teams: 0.33 x 10 rounds to 3, 0.5 x 10 = 5, 0.75 x 10 rounds to 8.
        assertThat(List.of(3, 4, 5, 6, 8, 9).stream().map(r -> labeler.tier(r, 10))).containsExactly(
                WindowTier.CONTENDER, WindowTier.FRINGE, WindowTier.FRINGE, WindowTier.RETOOL,
                WindowTier.RETOOL, WindowTier.REBUILD);
    }

    @Test
    void trendNeedsAShiftOfAQuarterOfTheLeague() {
        // 0.25 x 12 = 3 spots.
        assertThat(labeler.trend(2, 5, 12)).isEqualTo(WindowTrend.FALLING);
        assertThat(labeler.trend(2, 4, 12)).isEqualTo(WindowTrend.STEADY);
        assertThat(labeler.trend(11, 8, 12)).isEqualTo(WindowTrend.RISING);
    }

    @Test
    void strongNowButFallingIsAClosingWindow() {
        WindowLabel label = labeler.label(new WindowLabeler.Facts(SEASONS, List.of(2, 3, 6), 12, 28.4, 1, 2, 3000, 9));

        assertThat(label.tier()).isEqualTo(WindowTier.CONTENDER);
        assertThat(label.trend()).isEqualTo(WindowTrend.FALLING);
        assertThat(label.label()).isEqualTo("Contender (closing window)");
        assertThat(label.reasons()).containsExactly(
                "Projected 2nd of 12 in 2026, which is contender range.",
                "Drops to 6th by 2028 (4 spots).",
                "Starters average 28.4 years old, the oldest in the league.");
    }

    @Test
    void weakNowButClimbingIsARebuildOnTheRise() {
        WindowLabel label = labeler.label(new WindowLabeler.Facts(SEASONS, List.of(11, 9, 7), 12, 24.1, 11, 7, 15000, 1));

        assertThat(label.label()).isEqualTo("Rebuild (on the rise)");
        assertThat(label.reasons()).containsExactly(
                "Projected 11th of 12 in 2026, which is rebuild range.",
                "Climbs to 7th by 2028 (4 spots).",
                "Starters average 24.1 years old, the 2nd youngest in the league.",
                "Holds 7 upcoming picks, the most draft capital in the league.");
    }

    @Test
    void steadyTeamHasNoSuffixAndUnremarkableFactsAreLeftOut() {
        // A middle-aged lineup (6th oldest) and middling draft capital (5th) are not worth mentioning.
        WindowLabel label = labeler.label(new WindowLabeler.Facts(SEASONS, List.of(5, 5, 5), 12, 26.0, 6, 4, 8000, 5));

        assertThat(label.label()).isEqualTo("Fringe");
        assertThat(label.reasons()).containsExactly(
                "Projected 5th of 12 in 2026, which is fringe playoff range.",
                "Holds at 5th through 2028.");
    }
}
