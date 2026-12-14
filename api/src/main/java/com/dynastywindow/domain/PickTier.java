package com.dynastywindow.domain;

/** Where in a round a pick is expected to land. UNKNOWN is the market price when the slot isn't known yet. */
public enum PickTier {
    EARLY, MID, LATE, UNKNOWN;

    /** Tier for a known slot (1-based) in a draft of {@code teams} picks per round: thirds, rounded toward MID. */
    public static PickTier forSlot(int slot, int teams) {
        double position = (slot - 0.5) / teams;
        if (position < 1.0 / 3) {
            return EARLY;
        }
        if (position < 2.0 / 3) {
            return MID;
        }
        return LATE;
    }
}
