package com.dynastywindow.domain;

/** How a team stands at one position group, from its starters against the league and its startable backups. */
public enum DepthStatus {
    /** Starters below the league medians, or no startable backup: a buyer here. */
    THIN,
    /** Starters at or above the medians with some cover. */
    SOLID,
    /** Several startable backups beyond the lineup: a seller here. */
    DEEP
}
