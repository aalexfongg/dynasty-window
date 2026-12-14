package com.dynastywindow.web;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.DraftPick;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.Team;
import com.dynastywindow.domain.UserAccount;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.provider.LeagueProvider;
import com.dynastywindow.provider.ValueProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Leagues", description = "Sleeper users, leagues and rosters")
public class LeagueController {

    private final LeagueProvider leagues;
    private final ValueProvider values;
    private final Clock clock;

    public LeagueController(LeagueProvider leagues, ValueProvider values, Clock clock) {
        this.leagues = leagues;
        this.values = values;
        this.clock = clock;
    }

    @GetMapping("/users/{username}/leagues")
    @Operation(summary = "List a Sleeper user's leagues for a season, dynasty leagues first")
    public UserLeaguesResponse userLeagues(@PathVariable String username, @RequestParam(required = false) Integer season) {
        UserAccount user = leagues.user(username);
        int s = season != null ? season : leagues.nflState().data().leagueSeason();
        Cached<List<League>> result = leagues.leagues(user.userId(), s);
        List<LeagueSummary> summaries = result.data().stream()
                .sorted(Comparator.comparing(League::dynasty).reversed().thenComparing(League::name))
                .map(LeagueSummary::of)
                .toList();
        return new UserLeaguesResponse(user, s, summaries, Freshness.of(result, clock));
    }

    @GetMapping("/leagues/{leagueId}")
    @Operation(summary = "A league's settings, teams, pick ownership, and the value format used for it")
    public LeagueDetailResponse league(@PathVariable String leagueId) {
        Cached<League> league = leagues.league(leagueId);
        Cached<List<Team>> teams = leagues.teams(leagueId);
        Cached<List<DraftPick>> picks = leagues.draftPicks(leagueId);
        ValueFormat format = values.formatFor(league.data());
        Freshness freshness = Freshness.of(league.combine(teams, (a, b) -> a).combine(picks, (a, b) -> a), clock);
        return new LeagueDetailResponse(league.data(), teams.data(), picks.data(), format, values.sourceName(), freshness);
    }

    public record LeagueSummary(String leagueId, String name, int season, String status, boolean dynasty,
            int totalRosters, boolean superflex) {
        static LeagueSummary of(League l) {
            return new LeagueSummary(l.leagueId(), l.name(), l.season(), l.status().name(), l.dynasty(), l.totalRosters(), l.isSuperflex());
        }
    }

    public record UserLeaguesResponse(UserAccount user, int season, List<LeagueSummary> leagues, Freshness freshness) {}

    public record LeagueDetailResponse(League league, List<Team> teams, List<DraftPick> picks, ValueFormat valueFormat,
            String valueSource, Freshness freshness) {}
}
