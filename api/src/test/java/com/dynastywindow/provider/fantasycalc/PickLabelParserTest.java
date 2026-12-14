package com.dynastywindow.provider.fantasycalc;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import org.junit.jupiter.api.Test;

class PickLabelParserTest {

    @Test
    void parsesTieredPick() {
        assertThat(PickLabelParser.parse("2027 1st (Early)", 5005, 12))
                .contains(new PickValue("2027 1st (Early)", 2027, 1, PickTier.EARLY, null, 5005));
        assertThat(PickLabelParser.parse("2028 3rd (Late)", 900, 12)).get()
                .extracting(PickValue::round, PickValue::tier).containsExactly(3, PickTier.LATE);
    }

    @Test
    void untieredPickHasUnknownTier() {
        assertThat(PickLabelParser.parse("2029 2nd", 1500, 12)).get()
                .extracting(PickValue::season, PickValue::round, PickValue::tier).containsExactly(2029, 2, PickTier.UNKNOWN);
    }

    @Test
    void parsesExactSlotAndDerivesTier() {
        assertThat(PickLabelParser.parse("2026 Pick 1.04", 6000, 12))
                .contains(new PickValue("2026 Pick 1.04", 2026, 1, PickTier.EARLY, 4, 6000));
        assertThat(PickLabelParser.parse("2026 Pick 2.07", 2000, 12)).get().extracting(PickValue::tier).isEqualTo(PickTier.MID);
        assertThat(PickLabelParser.parse("2026 Pick 2.09", 2000, 12)).get().extracting(PickValue::tier).isEqualTo(PickTier.LATE);
    }

    @Test
    void rejectsUnknownLabels() {
        assertThat(PickLabelParser.parse("Some Player", 1, 12)).isEmpty();
        assertThat(PickLabelParser.parse(null, 1, 12)).isEmpty();
    }
}
