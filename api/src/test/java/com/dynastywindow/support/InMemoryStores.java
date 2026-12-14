package com.dynastywindow.support;

import com.dynastywindow.cache.PlayerStore;
import com.dynastywindow.cache.RefreshLog;
import com.dynastywindow.cache.ResponseCache;
import com.dynastywindow.cache.ValueSnapshotStore;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory versions of the cache stores, so provider tests run without Docker. The JDBC versions have their own test. */
public final class InMemoryStores {

    private InMemoryStores() {}

    public static class Responses implements ResponseCache {
        public final Map<String, Entry> entries = new ConcurrentHashMap<>();

        @Override
        public Optional<Entry> get(String key) {
            return Optional.ofNullable(entries.get(key));
        }

        @Override
        public void put(String key, String body, Instant fetchedAt) {
            entries.put(key, new Entry(body, fetchedAt));
        }
    }

    public static class Players implements PlayerStore {
        public final Map<String, Player> players = new ConcurrentHashMap<>();

        @Override
        public Map<String, Player> loadAll() {
            return new HashMap<>(players);
        }

        @Override
        public void upsertAll(Collection<Player> list, Instant fetchedAt) {
            list.forEach(p -> players.put(p.id(), p));
        }
    }

    public static class Snapshots implements ValueSnapshotStore {
        public final List<ValueSnapshot> snapshots = new ArrayList<>();

        @Override
        public synchronized Optional<ValueSnapshot> latest(String source, ValueFormat format) {
            return snapshots.stream()
                    .filter(s -> s.source().equals(source) && s.format().key().equals(format.key()))
                    .max(Comparator.comparing(ValueSnapshot::fetchedAt));
        }

        @Override
        public synchronized void save(ValueSnapshot snapshot) {
            snapshots.add(snapshot);
        }

        @Override
        public synchronized int deleteOlderThan(String source, ValueFormat format, Instant cutoff) {
            Optional<ValueSnapshot> keep = latest(source, format);
            int before = snapshots.size();
            snapshots.removeIf(s -> s.source().equals(source) && s.format().key().equals(format.key())
                    && s.fetchedAt().isBefore(cutoff) && !Optional.of(s).equals(keep));
            return before - snapshots.size();
        }
    }

    public static class Refreshes implements RefreshLog {
        public final Map<String, Status> statuses = new ConcurrentHashMap<>();

        @Override
        public Optional<Status> get(String source) {
            return Optional.ofNullable(statuses.get(source));
        }

        @Override
        public List<Status> all() {
            return statuses.values().stream().sorted(Comparator.comparing(Status::source)).toList();
        }

        @Override
        public void recordSuccess(String source, Instant at) {
            statuses.put(source, new Status(source, at, at, true, null));
        }

        @Override
        public void recordFailure(String source, Instant at, String detail) {
            Instant lastSuccess = get(source).map(Status::lastSuccessAt).orElse(null);
            statuses.put(source, new Status(source, lastSuccess, at, false, detail));
        }
    }
}
