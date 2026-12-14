package com.dynastywindow.cache;

import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import java.time.Instant;
import java.util.Optional;

/**
 * Dated value snapshots. Each refresh appends a snapshot rather than overwriting, so keeping history later is a
 * matter of changing the retention window, not the schema.
 */
public interface ValueSnapshotStore {

    Optional<ValueSnapshot> latest(String source, ValueFormat format);

    void save(ValueSnapshot snapshot);

    /** Deletes snapshots for the format fetched before the cutoff, always keeping the latest one. */
    int deleteOlderThan(String source, ValueFormat format, Instant cutoff);
}
