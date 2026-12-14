package com.dynastywindow.provider.fantasycalc;

import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses FantasyCalc pick names. Two forms are known:
 * <ul>
 *   <li>{@code "2027 1st (Early)"} / {@code "2027 1st"}: a future pick by tier, or untiered when the slot is unknown
 *   <li>{@code "2026 Pick 1.04"}: an exact slot, listed once the draft order is set
 * </ul>
 */
final class PickLabelParser {

    private static final Pattern TIERED = Pattern.compile("^(\\d{4}) (\\d+)(?:st|nd|rd|th)(?: \\((Early|Mid|Late)\\))?$");
    private static final Pattern SLOTTED = Pattern.compile("^(\\d{4}) Pick (\\d+)\\.(\\d+)$");

    private PickLabelParser() {}

    static Optional<PickValue> parse(String label, int value, int numTeams) {
        if (label == null) {
            return Optional.empty();
        }
        Matcher m = TIERED.matcher(label.trim());
        if (m.matches()) {
            PickTier tier = m.group(3) == null ? PickTier.UNKNOWN : PickTier.valueOf(m.group(3).toUpperCase());
            return Optional.of(new PickValue(label, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), tier, null, value));
        }
        m = SLOTTED.matcher(label.trim());
        if (m.matches()) {
            int slot = Integer.parseInt(m.group(3));
            return Optional.of(new PickValue(label, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                    PickTier.forSlot(slot, numTeams), slot, value));
        }
        return Optional.empty();
    }
}
