package com.dynastywindow.provider.sleeper;

import com.dynastywindow.cache.CachedFetcher;
import com.dynastywindow.cache.DailyDataset;
import com.dynastywindow.cache.PlayerStore;
import com.dynastywindow.cache.RefreshLog;
import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.NflState;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.Trade;
import com.dynastywindow.domain.UserAccount;
import com.dynastywindow.provider.LeagueProvider;
import com.dynastywindow.provider.NotFoundException;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.provider.sleeper.SleeperDtos.LeagueDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.LeagueUserDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.PlayerDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.RosterDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.StateDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.TradedPickDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.TransactionDto;
import com.dynastywindow.provider.sleeper.SleeperDtos.UserDto;
import com.dynastywindow.domain.LeagueStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link LeagueProvider} backed by Sleeper's public read-only API.
 *
 * <p>League-scoped responses go through a read-through Postgres cache with short TTLs (rosters change daily
 * during the season). The ~5 MB player catalog is a {@link DailyDataset}: fetched at most once per TTL (a day by
 * default, per Sleeper's guidance), persisted in the {@code player} table, and memoized in memory.
 */
public class SleeperLeagueProvider implements LeagueProvider {

    public static final String PLAYERS_SOURCE = "sleeper_players";

    /** Regular season plus playoffs; Sleeper has no transaction legs past 18. */
    static final int MAX_LEG = 18;
    private static final int HISTORY_PARALLELISM = 4;

    private static final TypeReference<List<LeagueDto>> LEAGUES = new TypeReference<>() {};
    private static final TypeReference<List<LeagueUserDto>> USERS = new TypeReference<>() {};
    private static final TypeReference<List<RosterDto>> ROSTERS = new TypeReference<>() {};
    private static final TypeReference<List<TradedPickDto>> TRADED_PICKS = new TypeReference<>() {};
    private static final TypeReference<List<TransactionDto>> TRANSACTIONS = new TypeReference<>() {};
    private static final TypeReference<Map<String, PlayerDto>> PLAYERS = new TypeReference<>() {};

    private final CachedFetcher fetcher;
    private final JsonMapper json;
    private final SleeperProperties props;
    private final DailyDataset<PlayerCatalog> players;

    public SleeperLeagueProvider(ResilientHttpClient client, ResilientHttpClient playersClient, CachedFetcher fetcher,
            PlayerStore playerStore, RefreshLog refreshLog, JsonMapper json, SleeperProperties props, Clock clock) {
        this.fetcher = fetcher;
        this.json = json;
        this.props = props;
        this.players = new DailyDataset<>(PLAYERS_SOURCE, props.playersTtl(), playersClient, refreshLog, clock,
                () -> loadStoredPlayers(playerStore, refreshLog),
                fetchedAt -> fetchPlayers(playersClient, playerStore, fetchedAt));
    }

    @Override
    public UserAccount user(String username) {
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        UserDto dto = parse(fetcher.fetch("sleeper:user:" + normalized, props.userTtl(),
                "No Sleeper user named " + username, "/user/{username}", normalized), UserDto.class).data();
        return new UserAccount(dto.userId(), dto.username(), dto.displayName());
    }

    @Override
    public Cached<List<League>> leagues(String userId, int season) {
        return parse(fetcher.fetch("sleeper:user-leagues:%s:%d".formatted(userId, season), props.leagueTtl(),
                "No leagues for user " + userId, "/user/{userId}/leagues/nfl/{season}", userId, season), LEAGUES)
                .map(list -> list.stream().map(SleeperMapper::league).toList());
    }

    @Override
    public Cached<League> league(String leagueId) {
        return parse(fetcher.fetch("sleeper:league:" + leagueId, props.leagueTtl(),
                "No Sleeper league " + leagueId, "/league/{leagueId}", leagueId), LeagueDto.class)
                .map(SleeperMapper::league);
    }

    @Override
    public Cached<List<Team>> teams(String leagueId) {
        Cached<List<RosterDto>> rosters = rosters(leagueId);
        Cached<List<LeagueUserDto>> users = parse(fetcher.fetch("sleeper:league-users:" + leagueId, props.leagueTtl(),
                "No Sleeper league " + leagueId, "/league/{leagueId}/users", leagueId), USERS);
        return rosters.combine(users, SleeperMapper::teams);
    }

    @Override
    public Cached<List<DraftPick>> draftPicks(String leagueId) {
        Cached<League> league = league(leagueId);
        Cached<List<Integer>> rosterIds = rosters(leagueId).map(rs -> rs.stream().map(RosterDto::rosterId).toList());
        Cached<List<TradedPickDto>> traded = parse(fetcher.fetch("sleeper:traded-picks:" + leagueId, props.rosterTtl(),
                "No Sleeper league " + leagueId, "/league/{leagueId}/traded_picks", leagueId), TRADED_PICKS);
        return league.combine(rosterIds, LeagueAndRosters::new)
                .combine(traded, (lr, t) -> SleeperMapper.draftPicks(lr.league(), lr.rosterIds(), t));
    }

    @Override
    public Cached<List<Trade>> trades(String leagueId, int week) {
        return parse(fetcher.fetch("sleeper:transactions:%s:%d".formatted(leagueId, week), props.leagueTtl(),
                "No Sleeper league " + leagueId, "/league/{leagueId}/transactions/{week}", leagueId, week), TRANSACTIONS)
                .map(SleeperMapper::trades);
    }

    @Override
    public Cached<List<Trade>> seasonTrades(League league) {
        Duration ttl = league.status() == LeagueStatus.COMPLETE ? props.historyTtl() : props.leagueTtl();
        // Sleeper groups transactions by "leg" (week); offseason trades land in leg 1. Weeks are fetched a few at a
        // time to stay well under Sleeper's rate limit while keeping a first, uncached load quick.
        try (ExecutorService pool = Executors.newFixedThreadPool(HISTORY_PARALLELISM, Thread.ofVirtual().factory())) {
            List<Future<Cached<List<Trade>>>> weeks = new ArrayList<>();
            for (int week = 1; week <= MAX_LEG; week++) {
                int w = week;
                weeks.add(pool.submit(() -> parse(fetcher.fetch(
                        "sleeper:transactions:%s:%d".formatted(league.leagueId(), w), ttl,
                        "No Sleeper league " + league.leagueId(), "/league/{leagueId}/transactions/{week}",
                        league.leagueId(), w), TRANSACTIONS).map(SleeperMapper::trades)));
            }
            Cached<List<Trade>> all = null;
            for (Future<Cached<List<Trade>>> f : weeks) {
                Cached<List<Trade>> week = await(f);
                all = all == null ? week : all.combine(week, SleeperLeagueProvider::concat);
            }
            return all.map(SleeperLeagueProvider::dedupe);
        }
    }

    private static <T> T await(Future<T> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while loading trades", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    private static List<Trade> concat(List<Trade> a, List<Trade> b) {
        List<Trade> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private static List<Trade> dedupe(List<Trade> trades) {
        Map<String, Trade> byId = new LinkedHashMap<>();
        trades.forEach(t -> byId.putIfAbsent(t.transactionId(), t));
        return List.copyOf(byId.values());
    }

    @Override
    public Cached<PlayerCatalog> players() {
        return players.get();
    }

    /** Refreshes the player catalog now, ignoring its age. For the scheduled daily refresh job. */
    public Cached<PlayerCatalog> refreshPlayers() {
        return players.forceRefresh();
    }

    @Override
    public Cached<NflState> nflState() {
        return parse(fetcher.fetch("sleeper:state", props.leagueTtl(), "NFL state unavailable", "/state/nfl"), StateDto.class)
                .map(SleeperMapper::state);
    }

    private Cached<List<RosterDto>> rosters(String leagueId) {
        return parse(fetcher.fetch("sleeper:rosters:" + leagueId, props.rosterTtl(),
                "No Sleeper league " + leagueId, "/league/{leagueId}/rosters", leagueId), ROSTERS);
    }

    private PlayerCatalog fetchPlayers(ResilientHttpClient client, PlayerStore store, Instant fetchedAt) {
        String body = client.get("/players/nfl");
        if (body == null) {
            throw new NotFoundException("Sleeper returned no players");
        }
        List<Player> list = SleeperMapper.players(json.readValue(body, PLAYERS));
        store.upsertAll(list, fetchedAt);
        return new PlayerCatalog(store.loadAll());
    }

    private static Optional<Cached<PlayerCatalog>> loadStoredPlayers(PlayerStore store, RefreshLog refreshLog) {
        Optional<Instant> refreshedAt = refreshLog.get(PLAYERS_SOURCE).map(RefreshLog.Status::lastSuccessAt);
        if (refreshedAt.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Player> stored = store.loadAll();
        return stored.isEmpty() ? Optional.empty() : Optional.of(Cached.fresh(new PlayerCatalog(stored), refreshedAt.get()));
    }

    private <T> Cached<T> parse(Cached<String> raw, Class<T> type) {
        return raw.map(body -> json.readValue(body, type));
    }

    private <T> Cached<T> parse(Cached<String> raw, TypeReference<T> type) {
        return raw.map(body -> json.readValue(body, type));
    }

    private record LeagueAndRosters(League league, List<Integer> rosterIds) {}
}
