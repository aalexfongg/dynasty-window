package com.dynastywindow.provider.fantasycalc;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * FantasyCalc's undocumented {@code /values/current} response: a JSON array of entries. Picks are entries whose
 * {@code player.position} is {@code PICK} and whose name is the pick label, e.g. "2027 1st (Early)". Shape confirmed
 * against {@code src/test/resources/fixtures/fantasycalc/values_current.json}.
 */
final class FantasyCalcDtos {

    private FantasyCalcDtos() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EntryDto(PlayerDto player, Integer value, Integer redraftValue, Integer overallRank, Integer positionRank,
            Integer trend30Day) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PlayerDto(Long id, String name, String sleeperId, String position, String maybeTeam, Double maybeAge) {}
}
