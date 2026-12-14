package com.dynastywindow.domain;

/** How a team's rank moves from this season to the last projected season. */
public enum WindowTrend {
    RISING, STEADY, FALLING;

    /** Suffix shown after the tier, e.g. "Contender (closing window)". Empty for a steady team. */
    public String suffixFor(WindowTier tier) {
        return switch (this) {
            case STEADY -> "";
            case RISING -> tier == WindowTier.CONTENDER ? "rising" : "on the rise";
            case FALLING -> tier == WindowTier.CONTENDER ? "closing window" : "trending down";
        };
    }
}
