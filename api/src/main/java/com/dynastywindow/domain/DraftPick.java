package com.dynastywindow.domain;

/**
 * A rookie draft pick.
 *
 * @param originalRosterId the roster the pick originally belonged to (its draft slot depends on this team's finish)
 * @param ownerRosterId the roster that owns it now
 */
public record DraftPick(int season, int round, int originalRosterId, int ownerRosterId) {

    public boolean isTraded() {
        return originalRosterId != ownerRosterId;
    }
}
