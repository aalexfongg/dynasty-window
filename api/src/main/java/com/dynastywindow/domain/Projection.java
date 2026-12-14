package com.dynastywindow.domain;

import java.util.List;

/**
 * Every team's projected window in a league.
 *
 * @param seasons the projected seasons, current first
 * @param teams sorted by current-season rank
 * @param benchWeight weight applied to bench players (starters count 1.0)
 * @param pickWeight weight applied to draft picks once their draft has happened
 */
public record Projection(
        String leagueId,
        String leagueName,
        List<Integer> seasons,
        List<TeamProjection> teams,
        double benchWeight,
        double pickWeight) {

    public Projection {
        seasons = List.copyOf(seasons);
        teams = List.copyOf(teams);
    }
}
