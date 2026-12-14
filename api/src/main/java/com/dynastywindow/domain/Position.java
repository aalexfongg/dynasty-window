package com.dynastywindow.domain;

/** A player's primary fantasy position. Anything we don't model (IDP, K) maps to a specific value or OTHER. */
public enum Position {
    QB, RB, WR, TE, K, DEF, DL, LB, DB, OTHER;

    public static Position parse(String raw) {
        if (raw == null) {
            return OTHER;
        }
        return switch (raw.toUpperCase()) {
            case "QB" -> QB;
            case "RB" -> RB;
            case "WR" -> WR;
            case "TE" -> TE;
            case "K" -> K;
            case "DEF" -> DEF;
            case "DL", "DE", "DT" -> DL;
            case "LB" -> LB;
            case "DB", "CB", "S" -> DB;
            default -> OTHER;
        };
    }

    public boolean isIdp() {
        return this == DL || this == LB || this == DB;
    }
}
