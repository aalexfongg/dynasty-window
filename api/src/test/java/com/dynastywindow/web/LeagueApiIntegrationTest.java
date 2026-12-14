package com.dynastywindow.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dynastywindow.TestcontainersConfig;
import com.dynastywindow.support.Fixtures;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** End to end: HTTP request -> controller -> providers -> WireMock (recorded fixtures) and Postgres caches. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class LeagueApiIntegrationTest {

    @RegisterExtension
    static WireMockExtension upstream = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void upstreamUrls(DynamicPropertyRegistry registry) {
        registry.add("providers.sleeper.base-url", () -> upstream.baseUrl() + "/v1");
        registry.add("providers.fantasycalc.base-url", upstream::baseUrl);
        registry.add("providers.http.initial-backoff", () -> "10ms");
    }

    private static final String LEAGUE = "/v1/league/" + Fixtures.LEAGUE_ID;

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void stubSleeper() {
        jdbc.execute("TRUNCATE upstream_cache");
        stub("/v1/state/nfl", "sleeper/state_nfl.json");
        stub("/v1/user/manager1", "sleeper/user.json");
        stub("/v1/user/" + Fixtures.USER_ID + "/leagues/nfl/2026", "sleeper/user_leagues.json");
        stub(LEAGUE, "sleeper/league.json");
        stub(LEAGUE + "/rosters", "sleeper/league_rosters.json");
        stub(LEAGUE + "/users", "sleeper/league_users.json");
        stub(LEAGUE + "/traded_picks", "sleeper/league_traded_picks.json");
        stub("/v1/players/nfl", "sleeper/players_nfl_subset.json");
        upstream.stubFor(WireMock.get(urlEqualTo("/v1/user/ghost")).willReturn(okJson("null")));
        upstream.stubFor(WireMock.get(urlPathEqualTo("/values/current")).willReturn(okJson(Fixtures.read("fantasycalc/values_current.json"))));
    }

    @Test
    void listsUserLeaguesForCurrentSeason() throws Exception {
        mockMvc.perform(get("/api/users/manager1/leagues"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.season").value(2026))
                .andExpect(jsonPath("$.user.userId").value(Fixtures.USER_ID))
                .andExpect(jsonPath("$.leagues[0].leagueId").value(Fixtures.LEAGUE_ID))
                .andExpect(jsonPath("$.leagues[0].dynasty").value(true))
                .andExpect(jsonPath("$.freshness.stale").value(false));
    }

    @Test
    void unknownUserIs404Problem() throws Exception {
        mockMvc.perform(get("/api/users/ghost/leagues"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    void returnsLeagueWithTeamsPicksAndValueFormat() throws Exception {
        mockMvc.perform(get("/api/leagues/" + Fixtures.LEAGUE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.league.dynasty").value(true))
                .andExpect(jsonPath("$.teams.length()").value(12))
                .andExpect(jsonPath("$.teams[0].teamName").value("Team 1"))
                .andExpect(jsonPath("$.picks.length()").value(108))
                .andExpect(jsonPath("$.valueFormat.numQbs").value(1))
                .andExpect(jsonPath("$.valueFormat.numTeams").value(12))
                .andExpect(jsonPath("$.valueFormat.ppr").value(0.0))
                .andExpect(jsonPath("$.valueFormat.approximations.length()").value(0))
                .andExpect(jsonPath("$.valueSource").value("FantasyCalc"));
    }

    @Test
    void projectsEveryTeamsWindow() throws Exception {
        mockMvc.perform(get("/api/leagues/" + Fixtures.LEAGUE_ID + "/projection"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seasons.length()").value(3))
                .andExpect(jsonPath("$.teams.length()").value(12))
                .andExpect(jsonPath("$.teams[0].seasons[0].rank").value(1))
                .andExpect(jsonPath("$.teams[0].seasons.length()").value(3))
                .andExpect(jsonPath("$.teams[0].window.label").isNotEmpty())
                .andExpect(jsonPath("$.weights.bench").value(0.2))
                .andExpect(jsonPath("$.sources.values.stale").value(false));
    }

    @Test
    void sleeperOutageWithNoCacheIs503Problem() throws Exception {
        upstream.stubFor(WireMock.get(urlEqualTo("/v1/league/42")).willReturn(aResponse().withStatus(503)));

        mockMvc.perform(get("/api/leagues/42"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.source").value("Sleeper"));
    }

    private static void stub(String path, String fixture) {
        upstream.stubFor(WireMock.get(urlEqualTo(path)).willReturn(okJson(Fixtures.read(fixture))));
    }
}
