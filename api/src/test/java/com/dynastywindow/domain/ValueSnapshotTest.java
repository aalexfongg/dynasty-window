package com.dynastywindow.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ValueSnapshotTest {

    private final ValueSnapshot snapshot = new ValueSnapshot("test", ValueFormat.exact(1, 12, 1), Instant.EPOCH, List.of(),
            List.of(
                    new PickValue("2027 1st (Early)", 2027, 1, PickTier.EARLY, null, 5000),
                    new PickValue("2027 1st", 2027, 1, PickTier.UNKNOWN, null, 3500),
                    new PickValue("2028 1st", 2028, 1, PickTier.UNKNOWN, null, 3200),
                    new PickValue("2026 Pick 1.01", 2026, 1, PickTier.EARLY, 1, 9000)));

    @Test
    void exactTierWins() {
        assertThat(snapshot.pick(2027, 1, PickTier.EARLY)).get().extracting(PickValue::value).isEqualTo(5000);
    }

    @Test
    void missingTierFallsBackToUntieredPrice() {
        assertThat(snapshot.pick(2027, 1, PickTier.LATE)).get().extracting(PickValue::value).isEqualTo(3500);
        assertThat(snapshot.pick(2028, 1, PickTier.EARLY)).get().extracting(PickValue::value).isEqualTo(3200);
    }

    @Test
    void seasonBeyondListedOnesUsesFurthestListedSeason() {
        assertThat(snapshot.pick(2030, 1, PickTier.MID)).get().extracting(PickValue::value).isEqualTo(3200);
    }

    @Test
    void exactSlotPicksAreNotUsedForGenericLookups() {
        assertThat(snapshot.pick(2026, 1, PickTier.EARLY)).get().extracting(PickValue::label).isEqualTo("2027 1st (Early)");
        assertThat(snapshot.pick(2027, 4, PickTier.EARLY)).isEmpty();
    }
}
