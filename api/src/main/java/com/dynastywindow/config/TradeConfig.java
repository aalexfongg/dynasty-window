package com.dynastywindow.config;

import com.dynastywindow.projection.ProjectionService;
import com.dynastywindow.provider.LeagueProvider;
import com.dynastywindow.trade.TradeHistoryService;
import com.dynastywindow.trade.TradeProperties;
import com.dynastywindow.trade.TradeService;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the trade engine with the tuning in {@code trades.yml}. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TradeProperties.class)
public class TradeConfig {

    @Bean
    TradeHistoryService tradeHistoryService(LeagueProvider leagues, TradeProperties props) {
        return new TradeHistoryService(leagues, props.profile());
    }

    @Bean
    TradeService tradeService(ProjectionService projections, LeagueProvider leagues, TradeHistoryService history,
            TradeProperties props, Clock clock) {
        return new TradeService(projections, leagues, history, props, clock);
    }
}
