package com.dynastywindow.projection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import java.util.List;
import org.junit.jupiter.api.Test;

class RedraftBlendTest {

    private static PlayerValue v(String id, int dynasty, int redraft) {
        return new PlayerValue(id, id, Position.WR, dynasty, redraft, 1, 1, 0);
    }

    // Dynasty totals 12,000 and redraft 6,000 over players that have both, so redraft is scaled x2.
    private final PlayerValue veteran = v("vet", 4000, 4000);   // productive now, little future value
    private final PlayerValue youngster = v("kid", 8000, 2000); // future value, modest this season
    private final PlayerValue injured = v("ir", 3000, 0);       // out for the season

    @Test
    void blendsRescaledRedraftIntoThisSeason() {
        RedraftBlend blend = new RedraftBlend(0.5, List.of(veteran, youngster, injured));

        assertThat(blend.scale()).isCloseTo(2.0, within(1e-9));
        // 0.5 x 4,000 + 0.5 x 2 x 4,000 = 6,000: the veteran is worth more this season than dynasty says.
        assertThat(blend.currentSeason(veteran)).isCloseTo(6000, within(1e-9));
        // 0.5 x 8,000 + 0.5 x 2 x 2,000 = 6,000: the youngster less.
        assertThat(blend.currentSeason(youngster)).isCloseTo(6000, within(1e-9));
        // No redraft value: only the dynasty half.
        assertThat(blend.currentSeason(injured)).isCloseTo(1500, within(1e-9));
        assertThat(blend.currentSeason(null)).isZero();
    }

    @Test
    void offWithZeroWeightOrWithoutRedraftValues() {
        assertThat(new RedraftBlend(0, List.of(veteran, youngster)).currentSeason(youngster)).isEqualTo(8000);
        RedraftBlend none = new RedraftBlend(0.5, List.of(v("a", 5000, 0)));
        assertThat(none.active()).isFalse();
        assertThat(none.currentSeason(v("a", 5000, 0))).isEqualTo(5000);
    }
}
