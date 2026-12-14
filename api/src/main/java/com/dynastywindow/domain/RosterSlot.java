package com.dynastywindow.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * A starting-lineup slot from a league's {@code roster_positions}, with the positions eligible to fill it.
 * BENCH, TAXI and RESERVE are not starting slots.
 */
public enum RosterSlot {
    QB(EnumSet.of(Position.QB)),
    RB(EnumSet.of(Position.RB)),
    WR(EnumSet.of(Position.WR)),
    TE(EnumSet.of(Position.TE)),
    FLEX(EnumSet.of(Position.RB, Position.WR, Position.TE)),
    WRRB_FLEX(EnumSet.of(Position.RB, Position.WR)),
    REC_FLEX(EnumSet.of(Position.WR, Position.TE)),
    SUPER_FLEX(EnumSet.of(Position.QB, Position.RB, Position.WR, Position.TE)),
    K(EnumSet.of(Position.K)),
    DEF(EnumSet.of(Position.DEF)),
    DL(EnumSet.of(Position.DL)),
    LB(EnumSet.of(Position.LB)),
    DB(EnumSet.of(Position.DB)),
    IDP_FLEX(EnumSet.of(Position.DL, Position.LB, Position.DB)),
    BENCH(EnumSet.noneOf(Position.class)),
    UNKNOWN(EnumSet.noneOf(Position.class));

    private final Set<Position> eligible;

    RosterSlot(Set<Position> eligible) {
        this.eligible = eligible;
    }

    public boolean accepts(Position position) {
        return eligible.contains(position);
    }

    public boolean isStarter() {
        return this != BENCH && this != UNKNOWN;
    }

    public boolean isIdp() {
        return this == DL || this == LB || this == DB || this == IDP_FLEX;
    }

    public static RosterSlot parse(String raw) {
        if (raw == null) {
            return UNKNOWN;
        }
        return switch (raw.toUpperCase()) {
            case "BN" -> BENCH;
            case "DE", "DT" -> DL;
            case "CB", "S" -> DB;
            default -> {
                try {
                    yield RosterSlot.valueOf(raw.toUpperCase());
                } catch (IllegalArgumentException e) {
                    yield UNKNOWN;
                }
            }
        };
    }
}
