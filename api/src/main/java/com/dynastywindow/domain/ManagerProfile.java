package com.dynastywindow.domain;

import java.util.List;
import java.util.Map;

/**
 * A manager's trading tendencies across every season of a league, keyed by Sleeper user ID so it follows the
 * person through roster changes and orphan takeovers.
 *
 * <p>Deliberately counts and ages only: old trades are never re-priced at today's values, since the value source
 * only knows current values and a 2023 trade judged by 2026 prices says more about hindsight than about the manager.
 *
 * @param seasons seasons of league history in which this manager owned a roster
 * @param averageAgeAcquired mean age (at the time of the trade) of players acquired, null when unknown
 * @param highlights short plain-English summaries, most telling first
 */
public record ManagerProfile(
        String userId,
        int seasons,
        int trades,
        double tradesPerSeason,
        int playersAcquired,
        int playersSent,
        int picksAcquired,
        int picksSent,
        Map<Position, Integer> positionsAcquired,
        Map<Position, Integer> positionsSent,
        Double averageAgeAcquired,
        Double averageAgeSent,
        List<String> highlights) {

    public ManagerProfile {
        positionsAcquired = Map.copyOf(positionsAcquired);
        positionsSent = Map.copyOf(positionsSent);
        highlights = List.copyOf(highlights);
    }
}
