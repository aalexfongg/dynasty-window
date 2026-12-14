package com.dynastywindow.config;

import com.dynastywindow.projection.ProjectionService;
import com.dynastywindow.projection.ProjectorProperties;
import com.dynastywindow.projection.WindowProjector;
import com.dynastywindow.provider.LeagueProvider;
import com.dynastywindow.provider.ValueProvider;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the window projector with the tuning in {@code projector.yml}. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ProjectorProperties.class)
public class ProjectorConfig {

    @Bean
    WindowProjector windowProjector(ProjectorProperties props) {
        return new WindowProjector(props);
    }

    @Bean
    ProjectionService projectionService(LeagueProvider leagues, ValueProvider values, WindowProjector projector, Clock clock) {
        return new ProjectionService(leagues, values, projector, clock);
    }
}
