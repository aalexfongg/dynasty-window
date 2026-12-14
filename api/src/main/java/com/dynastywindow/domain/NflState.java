package com.dynastywindow.domain;

/** Where the NFL calendar is now, according to the league provider. */
public record NflState(int season, int leagueSeason, int week, String seasonType) {}
