package com.dynastywindow.domain;

/**
 * How a team stands at one position group, from how its whole room ranks in the league, its starters against the
 * league medians, and its startable backups. Ordered weakest to strongest.
 */
public enum DepthStatus {
    /** Starters well below the league medians and a bottom-half room: a buyer here. */
    THIN,
    /** Around the middle of the league. */
    SOLID,
    /** A top-third room, but with little to spare beyond the lineup. */
    STRONG,
    /** Several startable backups, or a top-third room with one: a seller here. */
    DEEP
}
