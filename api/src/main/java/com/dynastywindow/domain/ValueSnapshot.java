package com.dynastywindow.domain;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every player and pick value from one source, for one format, at one point in time. Snapshots are stored with
 * their fetch time so a history of them can later drive rising/falling-value features.
 */
public record ValueSnapshot(String source, ValueFormat format, Instant fetchedAt, List<PlayerValue> players, List<PickValue> picks) {

    public ValueSnapshot {
        players = List.copyOf(players);
        picks = List.copyOf(picks);
    }

    public Map<String, PlayerValue> byPlayerId() {
        return players.stream().collect(Collectors.toUnmodifiableMap(PlayerValue::playerId, Function.identity(), (a, b) -> a));
    }

    public Optional<PlayerValue> player(String playerId) {
        return players.stream().filter(p -> p.playerId().equals(playerId)).findFirst();
    }

    /**
     * Value of a pick. Falls back from the requested tier to the round's untiered price, and from a season the
     * source doesn't list to the furthest-out season it does list for that round.
     */
    public Optional<PickValue> pick(int season, int round, PickTier tier) {
        List<PickValue> sameRound = picks.stream().filter(p -> p.round() == round && p.slot() == null).toList();
        Optional<Integer> bestSeason = sameRound.stream().map(PickValue::season)
                .filter(s -> s <= season).max(Comparator.naturalOrder());
        if (bestSeason.isEmpty()) {
            bestSeason = sameRound.stream().map(PickValue::season).min(Comparator.naturalOrder());
        }
        if (bestSeason.isEmpty()) {
            return Optional.empty();
        }
        int s = bestSeason.get();
        Optional<PickValue> exact = sameRound.stream().filter(p -> p.season() == s && p.tier() == tier).findFirst();
        return exact.or(() -> sameRound.stream().filter(p -> p.season() == s && p.tier() == PickTier.UNKNOWN).findFirst());
    }
}
