package com.dynastywindow.domain;

import java.util.List;

/**
 * A fantasy league and the settings the projector needs.
 *
 * @param season the season this league instance belongs to (Sleeper creates a new league ID each year)
 * @param rosterSlots every slot from {@code roster_positions}, bench included, in league order
 * @param draftRounds rounds in the league's rookie draft, used to enumerate owned picks
 */
public record League(
        String leagueId,
        String name,
        int season,
        LeagueStatus status,
        boolean dynasty,
        int totalRosters,
        List<RosterSlot> rosterSlots,
        ScoringFormat scoring,
        int draftRounds,
        String previousLeagueId) {

    public League {
        rosterSlots = List.copyOf(rosterSlots);
    }

    public List<RosterSlot> starterSlots() {
        return rosterSlots.stream().filter(RosterSlot::isStarter).toList();
    }

    public long count(RosterSlot slot) {
        return rosterSlots.stream().filter(s -> s == slot).count();
    }

    public boolean isSuperflex() {
        return count(RosterSlot.SUPER_FLEX) > 0 || count(RosterSlot.QB) > 1;
    }

    public boolean hasIdp() {
        return rosterSlots.stream().anyMatch(RosterSlot::isIdp);
    }

    /** The first rookie draft that hasn't happened yet: this season's before the draft, next season's after. */
    public int nextDraftSeason() {
        return switch (status) {
            case PRE_DRAFT, DRAFTING -> season;
            default -> season + 1;
        };
    }
}
