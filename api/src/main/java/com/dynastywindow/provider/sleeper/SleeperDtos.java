package com.dynastywindow.provider.sleeper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

/**
 * Sleeper API response shapes, limited to the fields we use. Shapes were confirmed against recorded responses
 * in {@code src/test/resources/fixtures/sleeper}.
 */
final class SleeperDtos {

    private SleeperDtos() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record UserDto(
            @JsonProperty("user_id") String userId,
            @JsonProperty("username") String username,
            @JsonProperty("display_name") String displayName) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record LeagueDto(
            @JsonProperty("league_id") String leagueId,
            @JsonProperty("name") String name,
            @JsonProperty("season") String season,
            @JsonProperty("status") String status,
            @JsonProperty("total_rosters") Integer totalRosters,
            @JsonProperty("roster_positions") List<String> rosterPositions,
            @JsonProperty("settings") Map<String, Object> settings,
            @JsonProperty("scoring_settings") Map<String, Double> scoringSettings,
            @JsonProperty("previous_league_id") String previousLeagueId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record LeagueUserDto(
            @JsonProperty("user_id") String userId,
            @JsonProperty("display_name") String displayName,
            @JsonProperty("metadata") Map<String, Object> metadata) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RosterDto(
            @JsonProperty("roster_id") int rosterId,
            @JsonProperty("owner_id") String ownerId,
            @JsonProperty("players") List<String> players,
            @JsonProperty("starters") List<String> starters,
            @JsonProperty("taxi") List<String> taxi,
            @JsonProperty("reserve") List<String> reserve,
            @JsonProperty("settings") Map<String, Object> settings) {}

    /** {@code roster_id} is the original owner; {@code owner_id} and {@code previous_owner_id} are roster IDs too. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record TradedPickDto(
            @JsonProperty("season") String season,
            @JsonProperty("round") int round,
            @JsonProperty("roster_id") int rosterId,
            @JsonProperty("owner_id") int ownerId,
            @JsonProperty("previous_owner_id") int previousOwnerId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TransactionDto(
            @JsonProperty("transaction_id") String transactionId,
            @JsonProperty("type") String type,
            @JsonProperty("status") String status,
            @JsonProperty("leg") Integer leg,
            @JsonProperty("status_updated") Long statusUpdated,
            @JsonProperty("created") Long created,
            @JsonProperty("roster_ids") List<Integer> rosterIds,
            @JsonProperty("adds") Map<String, Integer> adds,
            @JsonProperty("drops") Map<String, Integer> drops,
            @JsonProperty("draft_picks") List<TradedPickDto> draftPicks) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PlayerDto(
            @JsonProperty("player_id") String playerId,
            @JsonProperty("full_name") String fullName,
            @JsonProperty("first_name") String firstName,
            @JsonProperty("last_name") String lastName,
            @JsonProperty("position") String position,
            @JsonProperty("team") String team,
            @JsonProperty("birth_date") String birthDate,
            @JsonProperty("age") Integer age,
            @JsonProperty("years_exp") Integer yearsExp,
            @JsonProperty("status") String status) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record StateDto(
            @JsonProperty("season") String season,
            @JsonProperty("league_season") String leagueSeason,
            @JsonProperty("week") Integer week,
            @JsonProperty("season_type") String seasonType) {}
}
