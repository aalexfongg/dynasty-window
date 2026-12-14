package com.dynastywindow.domain;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Function;

/**
 * Data plus where it came from in time.
 *
 * @param asOf when the data was fetched from the upstream source
 * @param stale true when the upstream was unavailable and this is the last good copy, which the UI should flag
 */
public record Cached<T>(T data, Instant asOf, boolean stale) {

    public static <T> Cached<T> fresh(T data, Instant asOf) {
        return new Cached<>(data, asOf, false);
    }

    public Duration age(Clock clock) {
        return Duration.between(asOf, clock.instant());
    }

    public <R> Cached<R> map(Function<? super T, ? extends R> mapper) {
        return new Cached<>(mapper.apply(data), asOf, stale);
    }

    /** Combines two results: the combination is only as fresh as its oldest part. */
    public <U, R> Cached<R> combine(Cached<U> other, java.util.function.BiFunction<T, U, R> fn) {
        Instant oldest = asOf.isBefore(other.asOf) ? asOf : other.asOf;
        return new Cached<>(fn.apply(data, other.data), oldest, stale || other.stale);
    }
}
