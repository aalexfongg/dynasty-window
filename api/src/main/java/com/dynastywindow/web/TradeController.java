package com.dynastywindow.web;

import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.TradeSuggestion;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.projection.ProjectionService;
import com.dynastywindow.trade.TradeHistoryService;
import com.dynastywindow.trade.TradeProperties;
import com.dynastywindow.trade.TradeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Trade suggestions", description = "Win-win trades between your team and each league-mate")
public class TradeController {

    private final TradeService trades;
    private final TradeProperties props;
    private final Clock clock;

    public TradeController(TradeService trades, TradeProperties props, Clock clock) {
        this.trades = trades;
        this.props = props;
        this.clock = clock;
    }

    @GetMapping("/api/leagues/{leagueId}/trades")
    @Operation(summary = "Suggest trades that raise both teams' window-weighted strength",
            description = "Suggestions are ranked by your gain, the partner's likely acceptance (their gain, how well "
                    + "the deal suits their window, and their trade history), fairness with a consolidation premium and a "
                    + "waiver credit for the side that frees roster spots, "
                    + "and how well the two teams' positional depth complements each other. `teams` has every team's "
                    + "depth by position and manager trade profile, for filtering and context.")
    public TradesResponse trades(@PathVariable String leagueId,
            @Parameter(description = "Your roster ID in the league (from the projection's teams)") @RequestParam int rosterId) {
        TradeService.Result result = trades.suggest(leagueId, rosterId);
        ProjectionService.Result projected = result.projection();
        Projection p = projected.projection();
        Freshness league = Freshness.of(projected.league(), clock);
        Freshness players = Freshness.of(projected.players(), clock);
        Freshness values = Freshness.of(projected.values(), clock);
        TradeHistoryService.History h = result.history();
        Freshness overall = oldest(league, players, values);
        TradeProperties.Fairness f = props.fairness();
        return new TradesResponse(p.leagueId(), p.leagueName(), p.seasons(), projected.valueSource(), projected.format(),
                result.rosterId(), result.teams(), result.suggestions(),
                new HistorySummary(h.seasons(), h.trades(), h.complete(),
                        h.asOf() == null ? null : new Freshness(h.asOf(), Duration.between(h.asOf(), clock.instant()).toSeconds(), h.stale())),
                new Settings(f.minFairness(), f.maxPremium(), f.fullPremiumGap(), props.minGainPct()),
                overall, new ProjectionController.SourceFreshness(league, players, values));
    }

    private static Freshness oldest(Freshness... parts) {
        Freshness oldest = parts[0];
        boolean stale = false;
        for (Freshness f : parts) {
            if (f.asOf().isBefore(oldest.asOf())) {
                oldest = f;
            }
            stale |= f.stale();
        }
        return new Freshness(oldest.asOf(), oldest.ageSeconds(), stale);
    }

    public record TradesResponse(
            String leagueId,
            String leagueName,
            List<Integer> seasons,
            String valueSource,
            @Schema(description = "Value format used; non-empty `approximations` should be shown as a notice")
            ValueFormat valueFormat,
            @Schema(description = "The roster the suggestions are for")
            int rosterId,
            @Schema(description = "Every team, yours included, with window, positional depth and trade profile")
            List<TradeService.TeamOutlook> teams,
            @Schema(description = "Best first; at most a few per partner")
            List<TradeSuggestion> suggestions,
            HistorySummary history,
            Settings settings,
            Freshness freshness,
            ProjectionController.SourceFreshness sources) {}

    /**
     * @param complete false when an older season couldn't be loaded, so profiles may be missing trades
     */
    @Schema(description = "League trade history behind the manager profiles")
    public record HistorySummary(List<Integer> seasons, int trades, boolean complete, Freshness freshness) {}

    @Schema(description = "Fairness and win-win thresholds in effect")
    public record Settings(double minFairness, double maxPremium, double fullPremiumGap, double minGainPct) {}
}
