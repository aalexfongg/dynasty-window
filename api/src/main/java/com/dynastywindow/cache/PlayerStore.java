package com.dynastywindow.cache;

import com.dynastywindow.domain.Player;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;

/** The cached NFL player catalog. */
public interface PlayerStore {

    Map<String, Player> loadAll();

    /** Inserts or updates every player. Players the source no longer lists are kept, since old trades reference them. */
    void upsertAll(Collection<Player> players, Instant fetchedAt);
}
