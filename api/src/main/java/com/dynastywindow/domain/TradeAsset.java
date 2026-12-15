package com.dynastywindow.domain;

/**
 * A player or draft pick that moves in a suggested trade.
 *
 * @param id the Sleeper player ID, or for a pick "pick:season:round:originalRosterId"
 * @param position null for a pick
 * @param age the player's age this season, null for a pick or when unknown
 * @param marketValue today's market value from the value source (for a pick, at its estimated tier)
 */
public record TradeAsset(
        Kind kind,
        String id,
        String name,
        Position position,
        String nflTeam,
        Double age,
        int marketValue) {

    public enum Kind { PLAYER, PICK }

    public boolean isPick() {
        return kind == Kind.PICK;
    }
}
