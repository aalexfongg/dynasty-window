package com.dynastywindow.domain;

/**
 * An owned draft pick with its estimated market value.
 *
 * @param tier where in the round the pick is expected to land, from the original team's projected rank (UNKNOWN
 *     for drafts too far out to estimate)
 * @param label display text, e.g. "2027 1st (Early)" or "2028 2nd"
 */
public record ValuedPick(int season, int round, int originalRosterId, PickTier tier, int value, String label) {}
