package com.dynastywindow.domain;

import java.util.List;

/** One team's window: a label plus a projection for each season, current season first. */
public record TeamProjection(
        int rosterId,
        String ownerId,
        String ownerName,
        String teamName,
        WindowLabel window,
        List<SeasonProjection> seasons) {

    public TeamProjection {
        seasons = List.copyOf(seasons);
    }

    public SeasonProjection season(int yearOffset) {
        return seasons.get(yearOffset);
    }
}
