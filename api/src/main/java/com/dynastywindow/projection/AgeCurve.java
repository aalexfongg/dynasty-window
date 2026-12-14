package com.dynastywindow.projection;

import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * A position's value level by age, with 1.0 at the peak. Levels between configured ages are interpolated linearly;
 * ages outside the configured range use the nearest end.
 *
 * <p>Only the ratio between two ages matters: a player's projected value in {@code years} is today's market value
 * times {@code level(age + years) / level(age)}. Anchoring on today's market value means the curve only describes
 * how value changes, not how good the player is.
 */
public final class AgeCurve {

    /** A curve that never changes value, used for positions without a configured curve. */
    public static final AgeCurve FLAT = new AgeCurve(Map.of(0.0, 1.0));

    private final NavigableMap<Double, Double> levels;

    public AgeCurve(Map<Double, Double> levels) {
        if (levels.isEmpty()) {
            throw new IllegalArgumentException("An age curve needs at least one point");
        }
        levels.forEach((age, level) -> {
            if (level == null || level <= 0) {
                throw new IllegalArgumentException("Age curve levels must be positive, got " + level + " at age " + age);
            }
        });
        this.levels = new TreeMap<>(levels);
    }

    public double level(double age) {
        Map.Entry<Double, Double> floor = levels.floorEntry(age);
        Map.Entry<Double, Double> ceiling = levels.ceilingEntry(age);
        if (floor == null) {
            return ceiling.getValue();
        }
        if (ceiling == null || floor.getKey().equals(ceiling.getKey())) {
            return floor.getValue();
        }
        double t = (age - floor.getKey()) / (ceiling.getKey() - floor.getKey());
        return floor.getValue() + t * (ceiling.getValue() - floor.getValue());
    }

    /** Multiplier on today's value for a player of {@code age} after {@code years}. 1.0 when the age is unknown. */
    public double multiplier(Double age, int years) {
        if (age == null || years == 0) {
            return 1.0;
        }
        return level(age + years) / level(age);
    }
}
