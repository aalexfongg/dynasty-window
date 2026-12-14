package com.dynastywindow.domain;

public enum LeagueStatus {
    PRE_DRAFT, DRAFTING, IN_SEASON, COMPLETE, UNKNOWN;

    public static LeagueStatus parse(String raw) {
        if (raw == null) {
            return UNKNOWN;
        }
        try {
            return valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException e) {
            return UNKNOWN;
        }
    }
}
