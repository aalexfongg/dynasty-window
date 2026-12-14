package com.dynastywindow.domain;

/** A player's market value in one scoring format. {@code playerId} is the Sleeper player ID. */
public record PlayerValue(
        String playerId,
        String name,
        Position position,
        int value,
        int redraftValue,
        int overallRank,
        int positionRank,
        int trend30Day) {}
