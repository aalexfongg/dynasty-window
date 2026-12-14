package com.dynastywindow.cache;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** When each daily data source last refreshed, and whether the last attempt worked. Backs the data-age display. */
public interface RefreshLog {

    Optional<Status> get(String source);

    List<Status> all();

    void recordSuccess(String source, Instant at);

    void recordFailure(String source, Instant at, String detail);

    /**
     * @param lastSuccessAt when data was last refreshed successfully (null if never)
     * @param lastAttemptAt when a refresh was last tried
     * @param succeeded whether that last attempt worked
     */
    record Status(String source, Instant lastSuccessAt, Instant lastAttemptAt, boolean succeeded, String detail) {}
}
