package com.dynastywindow.projection;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.provider.LeagueProvider;
import com.dynastywindow.provider.ValueProvider;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/** Loads a league and its values from the providers (cached), then runs the {@link WindowProjector}. */
public class ProjectionService {

    private final LeagueProvider leagues;
    private final ValueProvider values;
    private final WindowProjector projector;
    private final Clock clock;

    public ProjectionService(LeagueProvider leagues, ValueProvider values, WindowProjector projector, Clock clock) {
        this.leagues = leagues;
        this.values = values;
        this.projector = projector;
        this.clock = clock;
    }

    /**
     * A projection plus the age of each input, so the UI can say how fresh it is.
     *
     * @param league league settings, rosters and pick ownership (Sleeper), as old as the oldest of the three
     * @param players the player catalog (Sleeper, refreshed daily)
     * @param values the market values (refreshed daily)
     */
    public record Result(Projection projection, ValueFormat format, String valueSource,
            Cached<?> league, Cached<?> players, Cached<?> values) {

        /** The value snapshot the projection used, when {@code values} carries one. */
        public java.util.Optional<ValueSnapshot> snapshot() {
            return values != null && values.data() instanceof ValueSnapshot s ? java.util.Optional.of(s) : java.util.Optional.empty();
        }
    }

    public Result project(String leagueId) {
        Cached<League> league = leagues.league(leagueId);
        Cached<List<Team>> teams = leagues.teams(leagueId);
        Cached<List<DraftPick>> picks = leagues.draftPicks(leagueId);
        Cached<PlayerCatalog> players = leagues.players();
        ValueFormat format = values.formatFor(league.data());
        Cached<ValueSnapshot> snapshot = values.values(format);

        Projection projection = projector.project(league.data(), teams.data(), picks.data(), players.data(),
                snapshot.data(), LocalDate.now(clock));
        Cached<?> leagueData = league.combine(teams, (a, b) -> a).combine(picks, (a, b) -> a);
        return new Result(projection, format, values.sourceName(), leagueData, players, snapshot);
    }
}
