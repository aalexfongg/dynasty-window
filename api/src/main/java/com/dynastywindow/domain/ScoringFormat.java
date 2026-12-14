package com.dynastywindow.domain;

/**
 * The scoring settings that change player values.
 *
 * @param pointsPerReception points per reception for every position (0, 0.5, 1 are standard)
 * @param tightEndPremium extra points per reception for tight ends (0 when the league has no TE premium)
 */
public record ScoringFormat(double pointsPerReception, double tightEndPremium) {}
