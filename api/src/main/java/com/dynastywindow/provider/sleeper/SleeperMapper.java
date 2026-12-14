package com.dynastywindow.provider.sleeper;

import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.LeagueStatus;
import com.dynastywindow.domain.NflState;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.ScoringFormat;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.Trade;
import com.dynastywindow.provider.sleeper.SleeperDtos.LeagueDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.LeagueUserDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.PlayerDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.RosterDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.StateDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.TradedPickDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.TransactionDto;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Maps Sleeper DTOs to the domain model. Pure functions, so they're tested directly against fixtures. */
final class SleeperMapper {

    /** Sleeper's {@code settings.type}: 0 redraft, 1 keeper, 2 dynasty. */
    static final int DYNASTY_LEAGUE_TYPE = 2;
    static final int PICK_SEASONS = 3;
    private static final int DEFAULT_DRAFT_ROUNDS = 4;

    private SleeperMapper() {}

    static League league(LeagueDto dto) {
        Map<String, Object> settings = dto.settings() == null ? Map.of() : dto.settings();
        Map<String, Double> scoring = dto.scoringSettings() == null ? Map.of() : dto.scoringSettings();
        List<RosterSlot> slots = dto.rosterPositions() == null ? List.of()
                : dto.rosterPositions().stream().map(RosterSlot::parse).toList();
        int rounds = intSetting(settings, "draft_rounds", DEFAULT_DRAFT_ROUNDS);
        return new League(
                dto.leagueId(),
                dto.name(),
                Integer.parseInt(dto.season()),
                LeagueStatus.parse(dto.status()),
                intSetting(settings, "type", 0) == DYNASTY_LEAGUE_TYPE,
                dto.totalRosters() == null ? intSetting(settings, "num_teams", 0) : dto.totalRosters(),
                slots,
                new ScoringFormat(orZero(scoring.get("rec")), orZero(scoring.get("bonus_rec_te"))),
                rounds > 0 ? rounds : DEFAULT_DRAFT_ROUNDS,
                dto.previousLeagueId());
    }

    static List<Team> teams(List<RosterDto> rosters, List<LeagueUserDto> users) {
        Map<String, LeagueUserDto> byId = users.stream()
                .collect(Collectors.toMap(LeagueUserDto::userId, Function.identity(), (a, b) -> a));
        return rosters.stream()
                .sorted(Comparator.comparingInt(RosterDto::rosterId))
                .map(r -> {
                    LeagueUserDto owner = r.ownerId() == null ? null : byId.get(r.ownerId());
                    String ownerName = owner == null ? null : owner.displayName();
                    String teamName = owner == null ? null : teamName(owner);
                    if (teamName == null) {
                        teamName = ownerName != null ? ownerName : "Team " + r.rosterId();
                    }
                    Map<String, Object> s = r.settings() == null ? Map.of() : r.settings();
                    double pointsFor = intSetting(s, "fpts", 0) + intSetting(s, "fpts_decimal", 0) / 100.0;
                    return new Team(r.rosterId(), r.ownerId(), ownerName, teamName,
                            orEmpty(r.players()), orEmpty(r.starters()), orEmpty(r.taxi()), orEmpty(r.reserve()),
                            new Team.Record(intSetting(s, "wins", 0), intSetting(s, "losses", 0), intSetting(s, "ties", 0), pointsFor));
                })
                .toList();
    }

    /**
     * Pick ownership for the next {@value #PICK_SEASONS} drafts: every roster starts with its own picks, then each
     * traded pick moves to its current owner. Sleeper only lists picks that have been traded.
     */
    static List<DraftPick> draftPicks(League league, Collection<Integer> rosterIds, List<TradedPickDto> traded) {
        int first = league.nextDraftSeason();
        Map<String, DraftPick> picks = new HashMap<>();
        for (int season = first; season < first + PICK_SEASONS; season++) {
            for (int round = 1; round <= league.draftRounds(); round++) {
                for (int rosterId : rosterIds) {
                    picks.put(pickKey(season, round, rosterId), new DraftPick(season, round, rosterId, rosterId));
                }
            }
        }
        for (TradedPickDto t : traded) {
            String key = pickKey(Integer.parseInt(t.season()), t.round(), t.rosterId());
            picks.computeIfPresent(key, (k, p) -> new DraftPick(p.season(), p.round(), p.originalRosterId(), t.ownerId()));
        }
        return picks.values().stream()
                .sorted(Comparator.comparingInt(DraftPick::season).thenComparingInt(DraftPick::round)
                        .thenComparingInt(DraftPick::originalRosterId))
                .toList();
    }

    static List<Trade> trades(List<TransactionDto> transactions) {
        return transactions.stream()
                .filter(t -> "trade".equals(t.type()) && "complete".equals(t.status()))
                .map(t -> new Trade(
                        t.transactionId(),
                        t.leg() == null ? 0 : t.leg(),
                        Instant.ofEpochMilli(t.statusUpdated() != null ? t.statusUpdated() : t.created()),
                        orEmpty(t.rosterIds()),
                        t.adds() == null ? Map.of() : t.adds(),
                        t.drops() == null ? Map.of() : t.drops(),
                        orEmpty(t.draftPicks()).stream()
                                .map(p -> new Trade.MovedPick(Integer.parseInt(p.season()), p.round(), p.rosterId(),
                                        p.previousOwnerId(), p.ownerId()))
                                .toList()))
                .toList();
    }

    static Player player(PlayerDto dto) {
        String name = dto.fullName();
        if (name == null) {
            name = (Objects.toString(dto.firstName(), "") + " " + Objects.toString(dto.lastName(), "")).trim();
        }
        return new Player(dto.playerId(), name.isEmpty() ? dto.playerId() : name, Position.parse(dto.position()),
                dto.team(), parseDate(dto.birthDate()), dto.age(), dto.yearsExp(), dto.status());
    }

    static List<Player> players(Map<String, PlayerDto> raw) {
        List<Player> players = new ArrayList<>(raw.size());
        raw.forEach((id, dto) -> players.add(player(dto.playerId() == null ? withId(dto, id) : dto)));
        return players;
    }

    static NflState state(StateDto dto) {
        int season = Integer.parseInt(dto.season());
        int leagueSeason = dto.leagueSeason() == null ? season : Integer.parseInt(dto.leagueSeason());
        return new NflState(season, leagueSeason, dto.week() == null ? 0 : dto.week(), dto.seasonType());
    }

    private static PlayerDto withId(PlayerDto d, String id) {
        return new PlayerDto(id, d.fullName(), d.firstName(), d.lastName(), d.position(), d.team(), d.birthDate(),
                d.age(), d.yearsExp(), d.status());
    }

    private static String teamName(LeagueUserDto user) {
        Object name = user.metadata() == null ? null : user.metadata().get("team_name");
        return name instanceof String s && !s.isBlank() ? s : null;
    }

    private static String pickKey(int season, int round, int originalRosterId) {
        return season + ":" + round + ":" + originalRosterId;
    }

    private static int intSetting(Map<String, Object> settings, String key, int fallback) {
        return settings.get(key) instanceof Number n ? n.intValue() : fallback;
    }

    private static double orZero(Double d) {
        return d == null ? 0 : d;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list.stream().filter(Objects::nonNull).toList();
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
