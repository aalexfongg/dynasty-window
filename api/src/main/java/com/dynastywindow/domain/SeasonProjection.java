package com.dynastywindow.domain;

import java.util.List;

/**
 * A team's projected strength in one season.
 *
 * @param yearOffset 0 for the current season, 1 and 2 for the following ones
 * @param strength starterValue + benchValue + pickValue, already weighted
 * @param rank 1 is the strongest team in the league that season
 * @param starterValue sum of projected starter values at full weight
 * @param benchValue sum of projected bench values times the bench weight
 * @param pickValue sum of pick values times the pick weight, for picks whose draft has happened by this season
 * @param averageStarterAge mean age of starters with a known age, or null when none are known
 * @param picks the picks counted this season
 */
public record SeasonProjection(
        int season,
        int yearOffset,
        int strength,
        int rank,
        WindowTier tier,
        int starterValue,
        int benchValue,
        int pickValue,
        Double averageStarterAge,
        List<LineupSpot> starters,
        List<ProjectedPlayer> bench,
        List<ValuedPick> picks) {

    public SeasonProjection {
        starters = List.copyOf(starters);
        bench = List.copyOf(bench);
        picks = List.copyOf(picks);
    }
}
