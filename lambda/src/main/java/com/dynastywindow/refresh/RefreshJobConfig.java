package com.dynastywindow.refresh;

import com.dynastywindow.cache.JdbcPlayerStore;
import com.dynastywindow.cache.JdbcRefreshLog;
import com.dynastywindow.cache.JdbcResponseCache;
import com.dynastywindow.cache.JdbcValueSnapshotStore;
import com.dynastywindow.config.ProviderConfig;
import com.dynastywindow.provider.fantasycalc.FantasyCalcValueProvider;
import com.dynastywindow.provider.sleeper.SleeperLeagueProvider;
import com.dynastywindow.serverless.DatabaseSettings;
import java.time.Clock;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import tools.jackson.databind.json.JsonMapper;

/**
 * A small Spring context for the refresh job: the API's {@link ProviderConfig}, its JDBC stores, and their
 * settings from the API's {@code application.yml}, without the web server or auto-configuration. Transactions are
 * enabled so a value snapshot is written all-or-nothing, as it is in the API. Starts in about a second.
 *
 * <p>Deliberately not annotated {@code @Configuration}: this module also packages the API, whose
 * {@code @SpringBootApplication} scans {@code com.dynastywindow}, and the API must not pick this up. It is only
 * ever registered explicitly, by {@link RefreshHandler}.
 */
@EnableTransactionManagement
@EnableConfigurationProperties(RefreshProperties.class)
@Import({ProviderConfig.class, JdbcPlayerStore.class, JdbcValueSnapshotStore.class, JdbcRefreshLog.class,
        JdbcResponseCache.class})
public class RefreshJobConfig {

    @Bean(destroyMethod = "destroy")
    SingleConnectionDataSource dataSource(DatabaseSettings db) {
        // The job is single-threaded and short, so one reused connection beats a pool.
        SingleConnectionDataSource ds = new SingleConnectionDataSource(db.url(), db.username(), db.password(), true);
        ds.setAutoCommit(true);
        return ds;
    }

    @Bean
    JdbcTemplate jdbcTemplate(DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean
    PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean
    JsonMapper jsonMapper() {
        return JsonMapper.builder().build();
    }

    @Bean
    Flyway flyway(DataSource dataSource) {
        return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load();
    }

    @Bean
    RefreshJob refreshJob(SleeperLeagueProvider sleeper, FantasyCalcValueProvider fantasyCalc, JdbcTemplate jdbc,
            Flyway flyway, RefreshProperties props, Clock clock) {
        return new RefreshJob(sleeper, fantasyCalc, jdbc, flyway, props, clock);
    }
}
