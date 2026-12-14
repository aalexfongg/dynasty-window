package com.dynastywindow.cache;

import java.time.Instant;
import java.util.Optional;

/** Raw upstream JSON responses keyed by request, used for league-scoped data that changes during the day. */
public interface ResponseCache {

    Optional<Entry> get(String key);

    void put(String key, String body, Instant fetchedAt);

    record Entry(String body, Instant fetchedAt) {}
}
