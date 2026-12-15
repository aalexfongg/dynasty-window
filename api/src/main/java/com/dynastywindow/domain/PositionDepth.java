package com.dynastywindow.domain;

/**
 * One team's depth at one position group this season.
 *
 * @param dedicatedSlots starting slots only this position can fill (QB counts superflex as a second QB slot)
 * @param starterValue projected value of the team's best {@code dedicatedSlots} players at the position
 * @param medianStarterValue league median of the same
 * @param shortfall how far the team's starters fall below the league median, summed slot by slot (0 when none)
 * @param weakestSlot the slot furthest below its median, e.g. "RB2", or null when none is below
 * @param startableBackups players outside the optimal lineup whose value clears the startable bar
 * @param backupValue projected value of those backups
 * @param needScore shortfall as a fraction of the medians, plus a small amount for having no startable backup
 * @param depthScore backup value as a fraction of the median starter at the position
 * @param roomValue everyone who starts at the position this season (FLEX included) plus half of the two best
 *     startable backups: the number teams are ranked on
 * @param leagueRank where the room ranks in the league, 1 = best
 */
public record PositionDepth(
        Position position,
        DepthStatus status,
        int dedicatedSlots,
        int starterValue,
        int medianStarterValue,
        int shortfall,
        String weakestSlot,
        int startableBackups,
        int backupValue,
        double needScore,
        double depthScore,
        int roomValue,
        int leagueRank) {}
