package com.dynastywindow.refresh;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.domain.PlayerCatalog;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import com.dynastywindow.provider.UpstreamUnavailableException;
import com.dynastywindow.provider.fantasycalc.FantasyCalcValueProvider;
import com.dynastywindow.provider.sleeper.SleeperLeagueProvider;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Refreshes the daily datasets: Sleeper's player catalog, then FantasyCalc values for every format in use.
 *
 * <p>It calls the same providers the API uses, so data is parsed, stored, pruned and logged in {@code data_refresh}
 * exactly as an on-demand refresh would. The API then finds today's copy in Postgres when its in-memory copy
 * expires, and page loads never wait on Sleeper or FantasyCalc. A source that fails keeps its previous copy (the
 * providers never overwrite good data with a failed fetch) and is reported, so the run fails and alarms.
 */
public class RefreshJob {

    private static final Logger log = LoggerFactory.getLogger(RefreshJob.class);

    private final SleeperLeagueProvider sleeper;
    private final FantasyCalcValueProvider fantasyCalc;
    private final JdbcTemplate jdbc;
    private final Flyway flyway;
    private final RefreshProperties props;
    private final Clock clock;

    public RefreshJob(SleeperLeagueProvider sleeper, FantasyCalcValueProvider fantasyCalc, JdbcTemplate jdbc,
            Flyway flyway, RefreshProperties props, Clock clock) {
        this.sleeper = sleeper;
        this.fantasyCalc = fantasyCalc;
        this.jdbc = jdbc;
        this.flyway = flyway;
        this.props = props;
        this.clock = clock;
    }

    public RefreshReport run() {
        Instant startedAt = clock.instant();
        // Whichever starts first on a new database, the API or this job, creates the schema. Flyway's lock makes
        // running both at once safe.
        flyway.migrate();

        List<RefreshReport.Item> items = new ArrayList<>();
        items.add(refresh(SleeperLeagueProvider.PLAYERS_SOURCE, sleeper::refreshPlayers, PlayerCatalog::size));
        for (ValueFormat format : formatsToRefresh()) {
            items.add(refresh(FantasyCalcValueProvider.SOURCE + ":" + format.key(), () -> fantasyCalc.refresh(format),
                    snapshot -> snapshot.players().size() + snapshot.picks().size()));
        }
        RefreshReport report = new RefreshReport(startedAt, clock.instant(), items);
        items.forEach(i -> log.info("{}: {} ({} rows, as of {}){}", i.source(), i.refreshed() ? "refreshed" : "FAILED",
                i.rows(), i.asOf(), i.error() == null ? "" : " - " + i.error()));
        return report;
    }

    /** The configured defaults plus every format someone has loaded within the active window. */
    List<ValueFormat> formatsToRefresh() {
        Set<String> keys = new LinkedHashSet<>(props.defaultFormats());
        keys.addAll(jdbc.queryForList("""
                SELECT format_key FROM value_snapshot WHERE source = ?
                GROUP BY format_key HAVING MAX(fetched_at) > ? ORDER BY format_key
                """, String.class, FantasyCalcValueProvider.SOURCE, Timestamp.from(clock.instant().minus(props.activeWindow()))));
        List<ValueFormat> formats = new ArrayList<>();
        for (String key : keys) {
            Optional<ValueFormat> format = ValueFormat.fromKey(key);
            format.ifPresentOrElse(formats::add, () -> log.warn("Skipping unrecognized value format {}", key));
        }
        return formats;
    }

    private static <T> RefreshReport.Item refresh(String source, Supplier<Cached<T>> refresh,
            java.util.function.ToIntFunction<T> rows) {
        try {
            Cached<T> result = refresh.get();
            return new RefreshReport.Item(source, !result.stale(), result.asOf(), rows.applyAsInt(result.data()),
                    result.stale() ? "source unavailable; kept the copy from " + result.asOf() : null);
        } catch (UpstreamUnavailableException e) {
            return new RefreshReport.Item(source, false, null, 0, e.getMessage());
        }
    }
}
