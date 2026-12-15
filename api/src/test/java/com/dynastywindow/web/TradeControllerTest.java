package com.dynastywindow.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dynastywindow.provider.NotFoundException;
import com.dynastywindow.trade.TradeFixtureLeague;
import com.dynastywindow.trade.TradeProperties;
import com.dynastywindow.trade.TradePropertiesTest;
import com.dynastywindow.trade.TradeService;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The JSON contract for the trades page: suggestions with both sides' gains, depth by team, and settings. */
@WebMvcTest(TradeController.class)
@Import(TradeControllerTest.Config.class)
class TradeControllerTest {

    static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        TradeProperties tradeProperties() throws IOException {
            return TradePropertiesTest.shipped();
        }
    }

    @Autowired MockMvc mockMvc;
    @MockitoBean TradeService service;

    @Test
    void returnsSuggestionsWithBothSidesAndDepth() throws Exception {
        when(service.suggest("TL", 1)).thenReturn(TradeFixtureLeague.result(NOW.minusSeconds(120)));

        mockMvc.perform(get("/api/leagues/TL/trades").param("rosterId", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rosterId").value(1))
                .andExpect(jsonPath("$.leagueName").value("Trade Fixture"))
                .andExpect(jsonPath("$.suggestions[0].partnerRosterId").value(2))
                .andExpect(jsonPath("$.suggestions[0].give[0].kind").value("PLAYER"))
                .andExpect(jsonPath("$.suggestions[0].get[0].position").value("QB"))
                .andExpect(jsonPath("$.suggestions[0].mine.changePct").isNumber())
                .andExpect(jsonPath("$.suggestions[0].partner.perSeasonChange.length()").value(3))
                .andExpect(jsonPath("$.suggestions[0].fairness.ratio").isNumber())
                .andExpect(jsonPath("$.suggestions[0].reasons[0]").isString())
                .andExpect(jsonPath("$.teams.length()").value(4))
                .andExpect(jsonPath("$.teams[?(@.rosterId == 1)].depth[0].position").value(org.hamcrest.Matchers.contains("QB")))
                .andExpect(jsonPath("$.teams[?(@.rosterId == 1)].depth[0].status").value(org.hamcrest.Matchers.contains("THIN")))
                .andExpect(jsonPath("$.teams[?(@.rosterId == 1)].fitWithYou").value(org.hamcrest.Matchers.contains(0.0)))
                .andExpect(jsonPath("$.history.seasons[1]").value(2025))
                .andExpect(jsonPath("$.history.freshness.ageSeconds").value(120))
                .andExpect(jsonPath("$.settings.maxPremium").value(0.15))
                .andExpect(jsonPath("$.freshness.ageSeconds").value(120));
    }

    @Test
    void unknownRosterIs404() throws Exception {
        when(service.suggest("TL", 99)).thenThrow(new NotFoundException("No roster 99 in league TL"));

        mockMvc.perform(get("/api/leagues/TL/trades").param("rosterId", "99")).andExpect(status().isNotFound());
    }

    @Test
    void rosterIdIsRequired() throws Exception {
        mockMvc.perform(get("/api/leagues/TL/trades")).andExpect(status().isBadRequest());
    }
}
