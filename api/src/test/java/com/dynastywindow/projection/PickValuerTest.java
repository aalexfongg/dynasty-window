package com.dynastywindow.projection;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.domain.ValuedPick;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PickValuerTest {

    private static final ValueSnapshot VALUES = new ValueSnapshot("test", ValueFormat.exact(1, 12, 1), Instant.EPOCH, List.of(), List.of(
            new PickValue("2027 1st (Early)", 2027, 1, PickTier.EARLY, null, 5000),
            new PickValue("2027 1st (Mid)", 2027, 1, PickTier.MID, null, 3300),
            new PickValue("2027 1st (Late)", 2027, 1, PickTier.LATE, null, 2600),
            new PickValue("2027 1st", 2027, 1, PickTier.UNKNOWN, null, 2800),
            new PickValue("2028 1st", 2028, 1, PickTier.UNKNOWN, null, 2300)));

    private final PickValuer valuer = new PickValuer();

    @Test
    void weakestTeamsPickEarlyAndStrongestLate() {
        // 12 teams: rank 12 picks 1st (Early), rank 1 picks 12th (Late). Thirds: slots 1-4 Early, 5-8 Mid, 9-12 Late.
        assertThat(PickValuer.tierForRank(12, 12)).isEqualTo(PickTier.EARLY);
        assertThat(PickValuer.tierForRank(9, 12)).isEqualTo(PickTier.EARLY);   // slot 4
        assertThat(PickValuer.tierForRank(8, 12)).isEqualTo(PickTier.MID);     // slot 5
        assertThat(PickValuer.tierForRank(5, 12)).isEqualTo(PickTier.MID);     // slot 8
        assertThat(PickValuer.tierForRank(4, 12)).isEqualTo(PickTier.LATE);    // slot 9
        assertThat(PickValuer.tierForRank(1, 12)).isEqualTo(PickTier.LATE);
    }

    @Test
    void pricesNextDraftPickByOriginalTeamsTier() {
        // Roster 3 owns roster 7's pick; roster 7 projects weak, so the pick is Early.
        ValuedPick pick = valuer.value(new DraftPick(2027, 1, 7, 3), 2027, Map.of(7, PickTier.EARLY, 3, PickTier.LATE), VALUES);

        assertThat(pick.tier()).isEqualTo(PickTier.EARLY);
        assertThat(pick.value()).isEqualTo(5000);
        assertThat(pick.label()).isEqualTo("2027 1st (Early)");
    }

    @Test
    void pricesLaterDraftsAtUntieredValue() {
        ValuedPick pick = valuer.value(new DraftPick(2028, 1, 7, 7), 2027, Map.of(7, PickTier.EARLY), VALUES);

        assertThat(pick.tier()).isEqualTo(PickTier.UNKNOWN);
        assertThat(pick.value()).isEqualTo(2300);
        assertThat(pick.label()).isEqualTo("2028 1st");
    }

    @Test
    void unlistedRoundIsWorthNothing() {
        assertThat(valuer.value(new DraftPick(2027, 5, 1, 1), 2027, Map.of(), VALUES).value()).isZero();
    }

    @Test
    void ordinals() {
        assertThat(List.of(1, 2, 3, 4, 11, 12, 13, 21, 22, 23).stream().map(PickValuer::ordinal))
                .containsExactly("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd");
    }
}
