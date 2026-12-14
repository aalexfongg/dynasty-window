package com.dynastywindow.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PickTierTest {

    @ParameterizedTest(name = "slot {0} of {1} is {2}")
    @CsvSource({
        "1, 12, EARLY", "4, 12, EARLY", "5, 12, MID", "8, 12, MID", "9, 12, LATE", "12, 12, LATE",
        "3, 10, EARLY", "4, 10, MID", "7, 10, MID", "8, 10, LATE",
    })
    void splitsRoundIntoThirds(int slot, int teams, PickTier expected) {
        assertThat(PickTier.forSlot(slot, teams)).isEqualTo(expected);
    }
}
