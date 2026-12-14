package com.dynastywindow.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.dynastywindow.TestcontainersConfig;
import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** The JDBC cache stores against real Postgres with the Flyway schema. */
@SpringBootTest
@Import(TestcontainersConfig.class)
class JdbcStoresIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-12-14T12:00:00Z");
    private static final ValueFormat FORMAT = ValueFormat.exact(2, 12, 1);

    @Autowired JdbcTemplate jdbc;
    @Autowired PlayerStore players;
    @Autowired ValueSnapshotStore snapshots;
    @Autowired ResponseCache responses;
    @Autowired RefreshLog refreshLog;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE player, value_snapshot, upstream_cache, data_refresh CASCADE");
    }

    @Test
    void upsertsAndLoadsPlayers() {
        Player gibbs = new Player("9221", "Jahmyr Gibbs", Position.RB, "DET", LocalDate.of(2002, 3, 20), 24, 3, "Active");
        Player bears = new Player("CHI", "Chicago Bears", Position.DEF, "CHI", null, null, null, null);
        players.upsertAll(List.of(gibbs, bears), T0);
        players.upsertAll(List.of(new Player("9221", "Jahmyr Gibbs", Position.RB, "DET", LocalDate.of(2002, 3, 20), 25, 4, "Active")), T0);

        assertThat(players.loadAll()).hasSize(2);
        assertThat(players.loadAll().get("9221").age()).isEqualTo(25);
        assertThat(players.loadAll().get("CHI")).isEqualTo(bears);
    }

    @Test
    void savesAndReadsLatestSnapshot() {
        snapshots.save(snapshot(T0, 100));
        snapshots.save(snapshot(T0.plus(1, ChronoUnit.DAYS), 200));

        ValueSnapshot latest = snapshots.latest("fantasycalc", FORMAT).orElseThrow();

        assertThat(latest.fetchedAt()).isEqualTo(T0.plus(1, ChronoUnit.DAYS));
        assertThat(latest.players()).singleElement().extracting(PlayerValue::value).isEqualTo(200);
        assertThat(latest.picks()).hasSize(2);
        assertThat(latest.pick(2027, 1, PickTier.EARLY)).get().extracting(PickValue::value).isEqualTo(5000);
        assertThat(snapshots.latest("fantasycalc", ValueFormat.exact(1, 12, 1))).isEmpty();
    }

    @Test
    void retentionKeepsLatestSnapshotEvenWhenOld() {
        snapshots.save(snapshot(T0, 100));
        snapshots.save(snapshot(T0.plus(1, ChronoUnit.DAYS), 200));

        int deleted = snapshots.deleteOlderThan("fantasycalc", FORMAT, T0.plus(30, ChronoUnit.DAYS));

        assertThat(deleted).isEqualTo(1);
        assertThat(snapshots.latest("fantasycalc", FORMAT)).get().extracting(ValueSnapshot::fetchedAt)
                .isEqualTo(T0.plus(1, ChronoUnit.DAYS));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_value", Integer.class)).isEqualTo(1);
    }

    @Test
    void responseCacheUpserts() {
        responses.put("k", "{\"a\": 1}", T0);
        responses.put("k", "[1, 2]", T0.plusSeconds(60));

        assertThat(responses.get("k")).get().satisfies(e -> {
            assertThat(e.body()).isEqualTo("[1, 2]");
            assertThat(e.fetchedAt()).isEqualTo(T0.plusSeconds(60));
        });
        assertThat(responses.get("missing")).isEmpty();
    }

    @Test
    void refreshLogKeepsLastSuccessAcrossFailures() {
        refreshLog.recordFailure("never", T0, "down");
        refreshLog.recordSuccess("src", T0);
        refreshLog.recordFailure("src", T0.plusSeconds(3600), "HTTP 503");

        assertThat(refreshLog.get("src")).get().satisfies(s -> {
            assertThat(s.lastSuccessAt()).isEqualTo(T0);
            assertThat(s.lastAttemptAt()).isEqualTo(T0.plusSeconds(3600));
            assertThat(s.succeeded()).isFalse();
            assertThat(s.detail()).isEqualTo("HTTP 503");
        });
        assertThat(refreshLog.get("never")).get().extracting(RefreshLog.Status::lastSuccessAt).isNull();
        assertThat(refreshLog.all()).extracting(RefreshLog.Status::source).containsExactly("never", "src");
    }

    private static ValueSnapshot snapshot(Instant at, int value) {
        return new ValueSnapshot("fantasycalc", FORMAT, at,
                List.of(new PlayerValue("9221", "Jahmyr Gibbs", Position.RB, value, 90, 1, 1, 5)),
                List.of(new PickValue("2027 1st (Early)", 2027, 1, PickTier.EARLY, null, 5000),
                        new PickValue("2026 Pick 1.04", 2026, 1, PickTier.EARLY, 4, 6000)));
    }
}
