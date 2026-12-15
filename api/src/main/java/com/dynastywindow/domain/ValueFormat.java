package com.dynastywindow.domain;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The market a value source is asked about. Leagues that don't match a supported market exactly are mapped to
 * the closest one and carry human-readable {@code approximations} for the UI.
 */
public record ValueFormat(int numQbs, int numTeams, double ppr, List<String> approximations) {

    private static final Pattern KEY = Pattern.compile("dynasty-qb(\\d+)-t(\\d+)-ppr(\\d+(?:\\.\\d+)?)");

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

    /** The inverse of {@link #key()}, for jobs that refresh every format already in the cache. */
    public static Optional<ValueFormat> fromKey(String key) {
        Matcher m = KEY.matcher(key);
        if (!m.matches()) {
            return Optional.empty();
        }
        return Optional.of(exact(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Double.parseDouble(m.group(3))));
    }
}
