package com.dynastywindow.domain;

import java.util.List;

/**
 * The market a value source is asked about. Leagues that don't match a supported market exactly are mapped to
 * the closest one and carry human-readable {@code approximations} for the UI.
 */
public record ValueFormat(int numQbs, int numTeams, double ppr, List<String> approximations) {

    public ValueFormat {
        approximations = List.copyOf(approximations);
    }

    public static ValueFormat exact(int numQbs, int numTeams, double ppr) {
        return new ValueFormat(numQbs, numTeams, ppr, List.of());
    }

    public boolean isApproximate() {
        return !approximations.isEmpty();
    }

    /** Cache key; approximations are presentation only and don't change which values are fetched. */
    public String key() {
        return "dynasty-qb%d-t%d-ppr%s".formatted(numQbs, numTeams, ppr == Math.rint(ppr) ? String.valueOf((int) ppr) : String.valueOf(ppr));
    }
}
