package com.dynastywindow.domain;

import java.util.List;

/**
 * One roster in a league joined with its owner.
 *
 * @param rosterId the league-local roster number (1..N), which Sleeper uses for pick ownership and trades
 * @param ownerId the owning user's ID, or null for an orphaned roster
 * @param playerIds every rostered player, including taxi and reserve
 */
public record Team(
        int rosterId,
        String ownerId,
        String ownerName,
        String teamName,
        List<String> playerIds,
        List<String> starterIds,
        List<String> taxiIds,
        List<String> reserveIds,
        Record record) {

    public Team {
        playerIds = List.copyOf(playerIds);
        starterIds = List.copyOf(starterIds);
        taxiIds = List.copyOf(taxiIds);
        reserveIds = List.copyOf(reserveIds);
    }

    public record Record(int wins, int losses, int ties, double pointsFor) {}
}
