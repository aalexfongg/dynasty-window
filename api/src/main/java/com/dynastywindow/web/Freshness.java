package com.dynastywindow.web;

import com.dynastywindow.domain.Cached;
import java.time.Clock;
import java.time.Instant;

/**
 * How old the data in a response is. {@code stale} means the source was unavailable and a cached copy was served.
 */
public record Freshness(Instant asOf, long ageSeconds, boolean stale) {

    public static Freshness of(Cached<?> cached, Clock clock) {
        return new Freshness(cached.asOf(), cached.age(clock).toSeconds(), cached.stale());
    }
}
