package com.dynastywindow.provider;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.NflState;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.Trade;
import com.dynastywindow.domain.UserAccount;
import java.util.List;

/**
 * Source of league, roster and player data. Sleeper is the only implementation today; the interface keeps the
 * projector and trade engine independent of it.
 *
 * <p>Every method returns {@link Cached} so callers can show how old the data is. Methods throw
 * {@link NotFoundException} for unknown users or leagues and {@link UpstreamUnavailableException} when the
 * source is down and nothing is cached.
 */
public interface LeagueProvider {

    UserAccount user(String username);

    Cached<List<League>> leagues(String userId, int season);

    Cached<League> league(String leagueId);

    /** Every roster in the league joined with its owner's name. */
    Cached<List<Team>> teams(String leagueId);

    /** Ownership of every pick in the next three rookie drafts, after applying traded picks. */
    Cached<List<DraftPick>> draftPicks(String leagueId);

    /** Completed trades processed in the given week (Sleeper calls this a "leg"). */
    Cached<List<Trade>> trades(String leagueId, int week);

    /**
     * Every completed trade in one season of a league, across all weeks, deduplicated. A finished season never
     * changes, so implementations may cache it much longer than the current one.
     */
    Cached<List<Trade>> seasonTrades(League league);

    /** Every NFL player, refreshed from the source at most once a day. */
    Cached<PlayerCatalog> players();

    Cached<NflState> nflState();
}
