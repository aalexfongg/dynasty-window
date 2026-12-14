package com.dynastywindow.domain;

import java.util.Map;
import java.util.Optional;

/** All known NFL players keyed by Sleeper player ID. */
public record PlayerCatalog(Map<String, Player> players) {

    public PlayerCatalog {
        players = Map.copyOf(players);
    }

    public Optional<Player> find(String playerId) {
        return Optional.ofNullable(players.get(playerId));
    }

    public int size() {
        return players.size();
    }
}
