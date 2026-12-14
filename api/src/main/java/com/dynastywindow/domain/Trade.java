package com.dynastywindow.domain;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * A completed trade.
 *
 * @param playersReceived player ID to the roster ID that received the player
 * @param playersSent player ID to the roster ID that gave the player up
 * @param picks picks that moved, with {@code ownerRosterId} as the receiving roster
 */
public record Trade(
        String transactionId,
        int week,
        Instant completedAt,
        List<Integer> rosterIds,
        Map<String, Integer> playersReceived,
        Map<String, Integer> playersSent,
        List<MovedPick> picks) {

    public Trade {
        rosterIds = List.copyOf(rosterIds);
        playersReceived = Map.copyOf(playersReceived);
        playersSent = Map.copyOf(playersSent);
        picks = List.copyOf(picks);
    }

    public record MovedPick(int season, int round, int originalRosterId, int fromRosterId, int toRosterId) {}
}
