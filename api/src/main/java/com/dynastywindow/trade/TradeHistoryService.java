package com.dynastywindow.trade;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.ManagerProfile;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.Trade;
import com.dynastywindow.provider.LeagueProvider;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Walks a league back through every past season and profiles each manager's trading.
 *
 * <p>Sleeper creates a new league ID every season and links it to the last one with {@code previous_league_id}, so
 * the chain is followed until it ends or {@code max-seasons} is reached. History is a light signal, so any failure
 * along the way stops the walk and returns what was gathered, flagged incomplete, instead of failing the request.
 */
public class TradeHistoryService {

    private static final Logger log = LoggerFactory.getLogger(TradeHistoryService.class);

    private final LeagueProvider leagues;
    private final TradeProperties.Profile props;

    public TradeHistoryService(LeagueProvider leagues, TradeProperties.Profile props) {
        this.leagues = leagues;
        this.props = props;
    }

    /**
     * @param profiles by Sleeper user ID
     * @param seasons the seasons read, newest first
     * @param complete false when a season couldn't be loaded and the walk stopped early
     * @param asOf when the oldest piece of history was fetched, or null when nothing was
     */
    public record History(Map<String, ManagerProfile> profiles, List<Integer> seasons, int trades, boolean complete,
            Instant asOf, boolean stale) {

        public History {
            profiles = Map.copyOf(profiles);
            seasons = List.copyOf(seasons);
        }

        public double leagueTradeRate() {
            return ManagerProfiler.leagueAverageRate(profiles);
        }
    }

    public History load(League current, PlayerCatalog catalog, LocalDate today) {
        List<ManagerProfiler.SeasonHistory> seasons = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        League league = current;
        boolean complete = true;
        Instant asOf = null;
        boolean stale = false;
        while (league != null && seasons.size() < props.maxSeasons() && visited.add(league.leagueId())) {
            try {
                Cached<List<Team>> teams = leagues.teams(league.leagueId());
                Cached<List<Trade>> trades = leagues.seasonTrades(league);
                Map<Integer, String> owners = new HashMap<>();
                teams.data().stream().filter(t -> t.ownerId() != null).forEach(t -> owners.put(t.rosterId(), t.ownerId()));
                seasons.add(new ManagerProfiler.SeasonHistory(league.season(), owners, trades.data()));
                for (Cached<?> c : List.of(teams, trades)) {
                    asOf = asOf == null || c.asOf().isBefore(asOf) ? c.asOf() : asOf;
                    stale |= c.stale();
                }
                String previous = league.previousLeagueId();
                league = isLink(previous) ? leagues.league(previous).data() : null;
            } catch (RuntimeException e) {
                log.warn("Stopped reading trade history at league {} ({}): {}", league.leagueId(), league.season(), e.toString());
                complete = false;
                league = null;
            }
        }
        Map<String, ManagerProfile> profiles = new ManagerProfiler(props.minEvents()).profiles(seasons, catalog, today);
        int trades = seasons.stream().mapToInt(s -> s.trades().size()).sum();
        return new History(profiles, seasons.stream().map(ManagerProfiler.SeasonHistory::season).toList(), trades,
                complete, asOf, stale);
    }

    /** Sleeper marks the first season with a null or "0" previous league. */
    private static boolean isLink(String leagueId) {
        return leagueId != null && !leagueId.isBlank() && !"0".equals(leagueId);
    }
}
