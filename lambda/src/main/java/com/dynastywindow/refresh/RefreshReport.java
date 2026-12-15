package com.dynastywindow.refresh;

import java.time.Instant;
import java.util.List;

/** What one run of the refresh job did, returned by the Lambda and logged. */
public record RefreshReport(Instant startedAt, Instant finishedAt, List<Item> items) {

    public RefreshReport {
        items = List.copyOf(items);
    }

    /**
     * @param source the dataset, as recorded in {@code data_refresh} (e.g. {@code sleeper_players})
     * @param refreshed true when fresh data was stored; false when the source failed and the old copy was kept
     * @param asOf when the copy now in the database was fetched (null if there is none)
     * @param rows players or values stored
     */
    public record Item(String source, boolean refreshed, Instant asOf, int rows, String error) {}

    public List<Item> failures() {
        return items.stream().filter(i -> !i.refreshed()).toList();
    }

    public boolean succeeded() {
        return failures().isEmpty();
    }
}
