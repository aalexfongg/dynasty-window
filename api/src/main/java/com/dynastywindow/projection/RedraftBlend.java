package com.dynastywindow.projection;

import com.dynastywindow.domain.PlayerValue;
import java.util.Collection;

/**
 * This season's value for a player: a blend of the dynasty value and the redraft (this season only) value.
 *
 * <p>Redraft values run on a smaller scale than dynasty values (they ignore future seasons), so they are rescaled
 * first: {@code scale = sum of dynasty values / sum of redraft values}, over players that have both. Then
 * {@code current = (1 - w) x dynasty + w x scale x redraft}. A player with no redraft value at all (an injured
 * player out for the year, a stashed rookie) gets only the dynasty share. If the source has no redraft values, the
 * blend is off and the dynasty value is used unchanged.
 */
public final class RedraftBlend {

    private final double weight;
    private final double scale;

    public RedraftBlend(double weight, Collection<PlayerValue> values) {
        long dynasty = 0;
        long redraft = 0;
        for (PlayerValue v : values) {
            if (v.value() > 0 && v.redraftValue() > 0) {
                dynasty += v.value();
                redraft += v.redraftValue();
            }
        }
        this.scale = redraft == 0 ? 0 : dynasty / (double) redraft;
        this.weight = redraft == 0 ? 0 : weight;
    }

    public double currentSeason(PlayerValue value) {
        if (value == null) {
            return 0;
        }
        return (1 - weight) * value.value() + weight * scale * value.redraftValue();
    }

    public boolean active() {
        return weight > 0;
    }

    double scale() {
        return scale;
    }
}
