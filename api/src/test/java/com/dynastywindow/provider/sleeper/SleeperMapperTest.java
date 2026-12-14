package com.dynastywindow.provider.sleeper;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.LeagueStatus;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.Trade;
import com.dynastywindow.provider.sleeper.SleeperDtos.LeagueDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.LeagueUserDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.PlayerDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.RosterDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.TradedPickDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.TransactionDto;
import com.dynastywindow.support.Fixtures;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Maps the recorded fixture league; expected values were checked by hand against the JSON. */
class SleeperMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static <T> T read(String fixture, TypeReference<T> type) {
        return JSON.readValue(Fixtures.read("sleeper/" + fixture), type);
    }

    private static League league() {
        return SleeperMapper.league(read("league.json", new TypeReference<LeagueDto>() {}));
    }

    @Test
    void mapsLeagueSettings() {
        League league = league();

        assertThat(league.leagueId()).isEqualTo(Fixtures.LEAGUE_ID);
        assertThat(league.season()).isEqualTo(2026);
        assertThat(league.status()).isEqualTo(LeagueStatus.IN_SEASON);
        assertThat(league.dynasty()).isTrue();
        assertThat(league.totalRosters()).isEqualTo(12);
        assertThat(league.draftRounds()).isEqualTo(3);
        assertThat(league.scoring().pointsPerReception()).isZero();
        assertThat(league.scoring().tightEndPremium()).isZero();
        assertThat(league.isSuperflex()).isFalse();
        assertThat(league.hasIdp()).isFalse();
        // QB RB RB WR WR TE FLEX FLEX K DEF + 8 bench
        assertThat(league.rosterSlots()).hasSize(18);
        assertThat(league.starterSlots()).containsExactly(RosterSlot.QB, RosterSlot.RB, RosterSlot.RB, RosterSlot.WR,
                RosterSlot.WR, RosterSlot.TE, RosterSlot.FLEX, RosterSlot.FLEX, RosterSlot.K, RosterSlot.DEF);
        assertThat(league.nextDraftSeason()).isEqualTo(2027);
    }

    @Test
    void joinsRostersWithOwners() {
        List<Team> teams = SleeperMapper.teams(
                read("league_rosters.json", new TypeReference<List<RosterDto>>() {}),
                read("league_users.json", new TypeReference<List<LeagueUserDto>>() {}));

        assertThat(teams).hasSize(12);
        Team first = teams.getFirst();
        assertThat(first.rosterId()).isEqualTo(1);
        assertThat(first.ownerId()).isEqualTo(Fixtures.USER_ID);
        assertThat(first.ownerName()).isEqualTo("manager1");
        assertThat(first.teamName()).isEqualTo("Team 1");
        assertThat(first.playerIds()).hasSize(21);
        assertThat(first.taxiIds()).containsExactly("13347");
        assertThat(first.reserveIds()).containsExactly("10232", "5859");
        assertThat(first.record().wins()).isEqualTo(9);
        assertThat(first.record().losses()).isEqualTo(4);
        assertThat(first.record().pointsFor()).isEqualTo(1781.88);
    }

    @Test
    void ownsNextThreeDraftsAfterApplyingTradedPicks() {
        List<DraftPick> picks = SleeperMapper.draftPicks(league(), List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12),
                read("league_traded_picks.json", new TypeReference<List<TradedPickDto>>() {}));

        // 2027-2029 x 3 rounds x 12 rosters; 2026 picks in the fixture are already used and ignored.
        assertThat(picks).hasSize(108);
        assertThat(picks).contains(new DraftPick(2027, 1, 1, 8), new DraftPick(2027, 1, 10, 11),
                new DraftPick(2028, 1, 10, 11), new DraftPick(2027, 2, 11, 8));
        assertThat(ownedBy(picks, 1)).hasSize(8);   // traded its 2027 1st
        assertThat(ownedBy(picks, 8)).hasSize(10);  // -2027 2nd, +roster 1's 2027 1st, +roster 11's 2027 2nd
        assertThat(ownedBy(picks, 10)).hasSize(6);  // traded 2027 1st and 2nd, 2028 1st
        assertThat(ownedBy(picks, 11)).hasSize(12); // -2027 2nd, +4 acquired
        assertThat(ownedBy(picks, 11).stream().filter(p -> p.season() == 2027 && p.round() == 1)).hasSize(2);
    }

    @Test
    void keepsOnlyCompletedTrades() {
        List<Trade> trades = SleeperMapper.trades(
                read("league_transactions_week1.json", new TypeReference<List<TransactionDto>>() {}));

        assertThat(trades).hasSize(2);
        Trade trade = trades.stream().filter(t -> t.transactionId().equals("1400888856739368960")).findFirst().orElseThrow();
        assertThat(trade.week()).isEqualTo(1);
        assertThat(trade.rosterIds()).containsExactly(4, 11);
        assertThat(trade.playersReceived()).containsExactly(Map.entry("7002", 4));
        assertThat(trade.playersSent()).containsExactly(Map.entry("7002", 11));
        assertThat(trade.picks()).containsExactly(new Trade.MovedPick(2026, 3, 4, 4, 11));
        assertThat(trade.completedAt()).isEqualTo(Instant.ofEpochMilli(1788589294890L));
    }

    @Test
    void mapsPlayersIncludingTeamDefenses() {
        Map<String, PlayerDto> raw = read("players_nfl_subset.json", new TypeReference<Map<String, PlayerDto>>() {});
        Map<String, Player> players = SleeperMapper.players(raw).stream()
                .collect(java.util.stream.Collectors.toMap(Player::id, p -> p));

        Player gibbs = players.get("9221");
        assertThat(gibbs.fullName()).isEqualTo("Jahmyr Gibbs");
        assertThat(gibbs.position()).isEqualTo(Position.RB);
        assertThat(gibbs.team()).isEqualTo("DET");
        assertThat(gibbs.birthDate()).isEqualTo(LocalDate.of(2002, 3, 20));
        assertThat(gibbs.ageOn(LocalDate.of(2027, 3, 20))).isCloseTo(25.0, org.assertj.core.data.Offset.offset(0.01));

        Player bears = players.get("CHI");
        assertThat(bears.fullName()).isEqualTo("Chicago Bears");
        assertThat(bears.position()).isEqualTo(Position.DEF);
    }

    private static List<DraftPick> ownedBy(List<DraftPick> picks, int rosterId) {
        return picks.stream().filter(p -> p.ownerRosterId() == rosterId).toList();
    }
}
