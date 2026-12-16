package com.dynastywindow.trade;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.League;
import com.dynastywindow.domain.ManagerProfile;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.PositionDepth;
import com.dynastywindow.domain.TeamProjection;
import com.dynastywindow.domain.TradeSuggestion;
import com.dynastywindow.domain.WindowLabel;
import com.dynastywindow.projection.ProjectionService;
import com.dynastywindow.provider.LeagueProvider;
import com.dynastywindow.provider.NotFoundException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Suggests win-win trades for one team: projects the league, measures every team's positional depth, profiles each
 * manager's trade history, then runs the {@link TradeFinder}.
 */
public class TradeService {

    private final ProjectionService projections;
    private final LeagueProvider leagues;
    private final TradeHistoryService history;
    private final TradeProperties props;
    private final TradeFinder finder;
    private final Clock clock;

    public TradeService(ProjectionService projections, LeagueProvider leagues, TradeHistoryService history,
            TradeProperties props, Clock clock) {
        this.projections = projections;
        this.leagues = leagues;
        this.history = history;
        this.props = props;
        this.finder = new TradeFinder(props);
        this.clock = clock;
    }

    /**
     * One team's outlook as a trade partner.
     *
     * @param windowWeights how much this season and the next two count for this team, from its window tier
     * @param windowStrength its window-weighted strength today
     * @param fitWithYou how well its depth complements the user's (0 for the user's own team)
     * @param profile its manager's trade history, or null when there is none
     */
    public record TeamOutlook(int rosterId, String teamName, String ownerName, WindowLabel window,
            List<Double> windowWeights, int windowStrength, List<PositionDepth> depth, double fitWithYou,
            ManagerProfile profile) {}

    public record Result(ProjectionService.Result projection, int rosterId, List<TeamOutlook> teams,
            List<TradeSuggestion> suggestions, TradeHistoryService.History history) {}

    public Result suggest(String leagueId, int rosterId) {
        ProjectionService.Result projected = projections.project(leagueId);
        boolean known = projected.projection().teams().stream().anyMatch(t -> t.rosterId() == rosterId);
        if (!known) {
            throw new NotFoundException("No roster " + rosterId + " in league " + leagueId);
        }
        League league = leagues.league(leagueId).data();
        Cached<PlayerCatalog> players = leagues.players();
        // An open roster spot is worth what this league's best free agents are worth on the market.
        int waiverValue = projected.snapshot()
                .map(s -> WaiverAdjustment.waiverValue(s.players(), LeagueModel.rosteredIds(projected.projection()),
                        props.fairness().waiver().poolSize()))
                .orElse(0);
        LeagueModel model = new LeagueModel(projected.projection(), league.rosterSlots(), props, waiverValue);
        DepthAnalyzer depth = new DepthAnalyzer(model, props.depth());
        TradeHistoryService.History past = history.load(league, players.data(), LocalDate.now(clock));

        Map<Integer, ManagerProfile> profiles = new HashMap<>();
        for (TeamProjection team : projected.projection().teams()) {
            if (team.ownerId() != null && past.profiles().containsKey(team.ownerId())) {
                profiles.put(team.rosterId(), past.profiles().get(team.ownerId()));
            }
        }
        List<TradeSuggestion> suggestions = finder.find(model, depth, rosterId, profiles, past.leagueTradeRate());
        List<TeamOutlook> teams = model.teams().stream().map(t -> new TeamOutlook(
                t.rosterId(),
                t.projection().teamName(),
                t.projection().ownerName(),
                t.projection().window(),
                t.weights(),
                (int) Math.round(t.windowStrength()),
                depth.depthList(t.rosterId()),
                t.rosterId() == rosterId ? 0 : Math.round(depth.complementarity(rosterId, t.rosterId()) * 100) / 100.0,
                profiles.get(t.rosterId()))).toList();
        return new Result(projected, rosterId, teams, suggestions, past);
    }
}
