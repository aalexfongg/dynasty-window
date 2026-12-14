package com.dynastywindow.web;

import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.TeamProjection;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.projection.ProjectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Window projector", description = "Every team's projected strength, rank and window over three seasons")
public class ProjectionController {

    private final ProjectionService projections;
    private final Clock clock;

    public ProjectionController(ProjectionService projections, Clock clock) {
        this.projections = projections;
        this.clock = clock;
    }

    @GetMapping("/api/leagues/{leagueId}/projection")
    @Operation(summary = "Project every team's strength, rank and window label for this season and the next two",
            description = "Teams are sorted by this season's rank. Each team has one entry per season in `seasons` "
                    + "(ready to plot as a series), the optimal starting lineup and bench for that season, and a "
                    + "window label with plain-English reasons. `freshness` is as old as the oldest input; "
                    + "`sources` breaks it down.")
    public ProjectionResponse projection(@PathVariable String leagueId) {
        ProjectionService.Result result = projections.project(leagueId);
        Projection p = result.projection();
        Freshness league = Freshness.of(result.league(), clock);
        Freshness players = Freshness.of(result.players(), clock);
        Freshness values = Freshness.of(result.values(), clock);
        Freshness overall = oldest(league, players, values);
        return new ProjectionResponse(p.leagueId(), p.leagueName(), p.seasons(), result.valueSource(), result.format(),
                new Weights(1.0, p.benchWeight(), p.pickWeight()), p.teams(), overall,
                new SourceFreshness(league, players, values));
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

    public record ProjectionResponse(
            String leagueId,
            String leagueName,
            @Schema(description = "Projected seasons, current first; each team's `seasons` array follows this order")
            List<Integer> seasons,
            String valueSource,
            @Schema(description = "Value format used; non-empty `approximations` should be shown as a notice")
            ValueFormat valueFormat,
            Weights weights,
            List<TeamProjection> teams,
            Freshness freshness,
            SourceFreshness sources) {}

    @Schema(description = "How each part of a roster counts toward strength")
    public record Weights(double starters, double bench, double picks) {}

    public record SourceFreshness(Freshness league, Freshness players, Freshness values) {}
}
