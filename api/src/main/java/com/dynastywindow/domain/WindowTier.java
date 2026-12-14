package com.dynastywindow.domain;

/** Where a team sits in the league for one season, from its projected rank. Ordered best to worst. */
public enum WindowTier {
    CONTENDER("Contender"),
    FRINGE("Fringe"),
    RETOOL("Retool"),
    REBUILD("Rebuild");

    private final String displayName;

    WindowTier(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
