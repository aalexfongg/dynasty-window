package com.dynastywindow.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.LineupSpot;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.ProjectedPlayer;
import com.dynastywindow.domain.Projection;
import com.dynastywindow.domain.RosterSlot;
import com.dynastywindow.domain.SeasonProjection;
import com.dynastywindow.domain.TeamProjection;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValuedPick;
import com.dynastywindow.domain.WindowLabel;
import com.dynastywindow.domain.WindowTier;
import com.dynastywindow.domain.WindowTrend;
import com.dynastywindow.projection.ProjectionService;
import com.dynastywindow.provider.NotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The JSON contract the frontend builds on: one series per team, labels with reasons, and per-source freshness. */
@WebMvcTest(ProjectionController.class)
@Import(ProjectionControllerTest.FixedClock.class)
class ProjectionControllerTest {

    static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");

    @TestConfiguration
    static class FixedClock {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired MockMvc mockMvc;
    @MockitoBean ProjectionService service;

    private static SeasonProjection season(int season, int k, int strength, int rank) {
        ProjectedPlayer qb = new ProjectedPlayer("4984", "Josh Allen", Position.QB, "BUF", 30.6 + k, 5134, 5134);
        List<ValuedPick> picks = k == 0 ? List.of() : List.of(new ValuedPick(2027, 1, 3, PickTier.LATE, 2572, "2027 1st (Late)"));
        return new SeasonProjection(season, k, strength, rank, WindowTier.CONTENDER, strength - 100, 100, 0, 27.1 + k,
                List.of(new LineupSpot(RosterSlot.QB, qb), new LineupSpot(RosterSlot.FLEX, null)), List.of(), picks);
    }

    @Test
    void returnsChartReadyProjection() throws Exception {
        TeamProjection team = new TeamProjection(3, "u3", "manager3", "Team 3",
                new WindowLabel(WindowTier.CONTENDER, WindowTrend.FALLING, "Contender (closing window)",
                        List.of("Projected 1st of 12 in 2026, which is contender range.", "Drops to 5th by 2028 (4 spots).")),
                List.of(season(2026, 0, 46000, 1), season(2027, 1, 41000, 3), season(2028, 2, 37000, 5)));
        Projection projection = new Projection("L1", "Fixture League", List.of(2026, 2027, 2028), List.of(team), 0.2, 0.5);
        when(service.project("L1")).thenReturn(new ProjectionService.Result(projection,
                new ValueFormat(1, 12, 1, List.of("TE premium (+0.5 per reception) isn't modeled")), "FantasyCalc",
                Cached.fresh("league", NOW.minusSeconds(60)),
                Cached.fresh("players", NOW.minusSeconds(3600)),
                new Cached<>("values", NOW.minusSeconds(90000), true)));

        mockMvc.perform(get("/api/leagues/L1/projection"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seasons[0]").value(2026))
                .andExpect(jsonPath("$.valueSource").value("FantasyCalc"))
                .andExpect(jsonPath("$.valueFormat.approximations[0]").exists())
                .andExpect(jsonPath("$.weights.starters").value(1.0))
                .andExpect(jsonPath("$.weights.bench").value(0.2))
                .andExpect(jsonPath("$.weights.picks").value(0.5))
                .andExpect(jsonPath("$.teams[0].teamName").value("Team 3"))
                .andExpect(jsonPath("$.teams[0].window.tier").value("CONTENDER"))
                .andExpect(jsonPath("$.teams[0].window.trend").value("FALLING"))
                .andExpect(jsonPath("$.teams[0].window.label").value("Contender (closing window)"))
                .andExpect(jsonPath("$.teams[0].window.reasons.length()").value(2))
                .andExpect(jsonPath("$.teams[0].seasons[*].strength").value(org.hamcrest.Matchers.contains(46000, 41000, 37000)))
                .andExpect(jsonPath("$.teams[0].seasons[*].rank").value(org.hamcrest.Matchers.contains(1, 3, 5)))
                .andExpect(jsonPath("$.teams[0].seasons[0].starters[0].slot").value("QB"))
                .andExpect(jsonPath("$.teams[0].seasons[0].starters[0].player.name").value("Josh Allen"))
                .andExpect(jsonPath("$.teams[0].seasons[0].starters[1].player").isEmpty())
                .andExpect(jsonPath("$.teams[0].seasons[1].picks[0].label").value("2027 1st (Late)"))
                // Overall freshness is the oldest input (values, 25 hours) and stale if any input is.
                .andExpect(jsonPath("$.freshness.ageSeconds").value(90000))
                .andExpect(jsonPath("$.freshness.stale").value(true))
                .andExpect(jsonPath("$.sources.league.ageSeconds").value(60))
                .andExpect(jsonPath("$.sources.players.stale").value(false))
                .andExpect(jsonPath("$.sources.values.stale").value(true));
    }

    @Test
    void unknownLeagueIs404Problem() throws Exception {
        when(service.project("nope")).thenThrow(new NotFoundException("No Sleeper league with ID nope"));

        mockMvc.perform(get("/api/leagues/nope/projection"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }
}
