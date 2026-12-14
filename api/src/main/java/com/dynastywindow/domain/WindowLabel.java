package com.dynastywindow.domain;

import java.util.List;

/**
 * A team's competitive window: its tier this season, where it is heading, and why.
 *
 * @param label display text, e.g. "Contender (closing window)"
 * @param reasons short plain-English sentences explaining the label, most important first
 */
public record WindowLabel(WindowTier tier, WindowTrend trend, String label, List<String> reasons) {

    public WindowLabel {
        reasons = List.copyOf(reasons);
    }

    public static String display(WindowTier tier, WindowTrend trend) {
        String suffix = trend.suffixFor(tier);
        return suffix.isEmpty() ? tier.displayName() : tier.displayName() + " (" + suffix + ")";
    }
}
