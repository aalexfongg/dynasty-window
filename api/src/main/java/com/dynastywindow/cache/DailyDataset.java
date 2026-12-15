package com.dynastywindow.cache;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.provider.UpstreamUnavailableException;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.provider.http.UpstreamException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

/**
 * A large dataset (the player catalog, one format's values) that is refreshed from its source at most once per
 * TTL, persisted in Postgres, and memoized in memory.
 *
 * <p>Reads go memory, then database, then upstream. The database is checked again whenever the memoized copy
 * expires, so a copy written by the scheduled refresh job is picked up without calling the upstream. Only one thread refreshes at a time; others wait and reuse
 * its result. If the refresh fails the previous copy is served and marked stale, and the failure is recorded in
 * the {@link RefreshLog} so the UI can show the data's age.
 */
public final class DailyDataset<T> {

    private static final Logger log = LoggerFactory.getLogger(DailyDataset.class);

    private final String source;
    private final Duration ttl;
    private final ResilientHttpClient client;
    private final RefreshLog refreshLog;
    private final Clock clock;
    private final Supplier<Optional<Cached<T>>> loadStored;
    private final Function<Instant, T> fetchAndStore;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile Cached<T> memo;

    /**
     * @param loadStored reads the persisted copy and when it was fetched
     * @param fetchAndStore calls the upstream, persists the result with the given fetch time, and returns it
     */
    public DailyDataset(String source, Duration ttl, ResilientHttpClient client, RefreshLog refreshLog, Clock clock,
            Supplier<Optional<Cached<T>>> loadStored, Function<Instant, T> fetchAndStore) {
        this.source = source;
        this.ttl = ttl;
        this.client = client;
        this.refreshLog = refreshLog;
        this.clock = clock;
        this.loadStored = loadStored;
        this.fetchAndStore = fetchAndStore;
    }

    public Cached<T> get() {
        Cached<T> current = memo;
        if (current != null && !current.stale() && isFresh(current)) {
            return current;
        }
        lock.lock();
        try {
            current = memo;
            if (current != null && !current.stale() && isFresh(current)) {
                return current;
            }
            if (current != null && client.coolingDown()) {
                return markStale(current);
            }
            // Before calling the upstream, check the database: another process (the daily refresh Lambda, or
            // another API instance) may have stored a newer copy since this one was memoized.
            Cached<T> stored = loadStored.get().orElse(null);
            if (stored != null && (current == null || stored.asOf().isAfter(current.asOf()))) {
                if (isFresh(stored)) {
                    memo = stored;
                    return stored;
                }
                current = stored;
            }
            return refresh(current);
        } finally {
            lock.unlock();
        }
    }

    /** Refreshes now regardless of age, e.g. from a scheduled job. Returns the new data or the stale fallback. */
    public Cached<T> forceRefresh() {
        lock.lock();
        try {
            Cached<T> current = memo != null ? memo : loadStored.get().orElse(null);
            return refresh(current);
        } finally {
            lock.unlock();
        }
    }

    private Cached<T> refresh(Cached<T> previous) {
        Instant now = clock.instant();
        try {
            T data = fetchAndStore.apply(now);
            refreshLog.recordSuccess(source, now);
            memo = Cached.fresh(data, now);
            return memo;
        } catch (UpstreamException | JacksonException e) {
            refreshLog.recordFailure(source, now, e.getMessage());
            if (previous != null) {
                log.warn("Refresh of {} failed; serving copy from {}: {}", source, previous.asOf(), e.getMessage());
                return markStale(previous);
            }
            throw new UpstreamUnavailableException(client.name(), client.name() + " is unavailable and " + source + " was never cached", e);
        }
    }

    private Cached<T> markStale(Cached<T> data) {
        memo = new Cached<>(data.data(), data.asOf(), true);
        return memo;
    }

    private boolean isFresh(Cached<T> data) {
        return data.asOf().plus(ttl).isAfter(clock.instant());
    }
}
