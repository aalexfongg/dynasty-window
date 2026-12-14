package com.dynastywindow.domain;

/**
 * A rostered player's value in one projected season.
 *
 * @param age age in that season, or null when unknown (no age adjustment is applied)
 * @param marketValue today's market value from the value source
 * @param projectedValue market value adjusted by the position's age curve for that season
 */
public record ProjectedPlayer(
        String playerId,
        String name,
        Position position,
        String nflTeam,
        Double age,
        int marketValue,
        int projectedValue) {}
