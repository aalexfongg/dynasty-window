package com.dynastywindow.config;

import com.dynastywindow.cache.CachedFetcher;
import com.dynastywindow.cache.PlayerStore;
import com.dynastywindow.cache.RefreshLog;
import com.dynastywindow.cache.ResponseCache;
import com.dynastywindow.cache.ValueSnapshotStore;
import com.dynastywindow.provider.fantasycalc.FantasyCalcProperties;
import com.dynastywindow.provider.fantasycalc.FantasyCalcValueProvider;
import com.dynastywindow.provider.http.HttpSettings;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.provider.sleeper.SleeperLeagueProvider;
import com.dynastywindow.provider.sleeper.SleeperProperties;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** Wires the Sleeper and FantasyCalc providers. Swap a bean here to change data sources. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({HttpSettings.class, SleeperProperties.class, FantasyCalcProperties.class})
public class ProviderConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SleeperLeagueProvider sleeperLeagueProvider(SleeperProperties props, HttpSettings http, ResponseCache cache,
            PlayerStore playerStore, RefreshLog refreshLog, JsonMapper json, Clock clock) {
        HttpSettings settings = http;
        ResilientHttpClient client = new ResilientHttpClient("Sleeper", props.baseUrl(), settings, clock);
        ResilientHttpClient playersClient = new ResilientHttpClient("Sleeper", props.baseUrl(),
                settings.withReadTimeout(props.playersReadTimeout()), clock);
        return new SleeperLeagueProvider(client, playersClient, new CachedFetcher(client, cache, clock), playerStore,
                refreshLog, json, props, clock);
    }

    @Bean
    FantasyCalcValueProvider fantasyCalcValueProvider(FantasyCalcProperties props, HttpSettings http,
            ValueSnapshotStore store, RefreshLog refreshLog, JsonMapper json, Clock clock) {
        ResilientHttpClient client = new ResilientHttpClient("FantasyCalc", props.baseUrl(), http, clock);
        return new FantasyCalcValueProvider(client, store, refreshLog, json, props, clock);
    }
}
