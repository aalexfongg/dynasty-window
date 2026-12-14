package com.dynastywindow.domain;

/** The market value of a generic pick, e.g. "2027 1st (Early)". {@code slot} is set only for exact picks like 1.04. */
public record PickValue(String label, int season, int round, PickTier tier, Integer slot, int value) {}
