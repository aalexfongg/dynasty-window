package com.dynastywindow.cache;

import com.dynastywindow.domain.PickTier;
import com.dynastywindow.domain.PickValue;
import com.dynastywindow.domain.PlayerValue;
import com.dynastywindow.domain.Position;
import com.dynastywindow.domain.ValueFormat;
import com.dynastywindow.domain.ValueSnapshot;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcValueSnapshotStore implements ValueSnapshotStore {

    private final JdbcTemplate jdbc;

    public JdbcValueSnapshotStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ValueSnapshot> latest(String source, ValueFormat format) {
        List<Object[]> heads = jdbc.query("""
                SELECT id, fetched_at FROM value_snapshot
                WHERE source = ? AND format_key = ? ORDER BY fetched_at DESC LIMIT 1
                """, (rs, n) -> new Object[] {rs.getLong(1), rs.getTimestamp(2).toInstant()}, source, format.key());
        if (heads.isEmpty()) {
            return Optional.empty();
        }
        long id = (Long) heads.getFirst()[0];
        Instant fetchedAt = (Instant) heads.getFirst()[1];
        List<PlayerValue> players = jdbc.query("""
                SELECT player_id, name, position, value, redraft_value, overall_rank, position_rank, trend_30_day
                FROM player_value WHERE snapshot_id = ? ORDER BY overall_rank
                """, (rs, n) -> new PlayerValue(rs.getString(1), rs.getString(2), Position.parse(rs.getString(3)),
                rs.getInt(4), rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8)), id);
        List<PickValue> picks = jdbc.query("""
                SELECT label, season, round, tier, slot, value FROM pick_value WHERE snapshot_id = ?
                ORDER BY season, round, slot NULLS LAST, tier
                """, (rs, n) -> new PickValue(rs.getString(1), rs.getInt(2), rs.getInt(3), PickTier.valueOf(rs.getString(4)),
                rs.getObject(5, Integer.class), rs.getInt(6)), id);
        return Optional.of(new ValueSnapshot(source, format, fetchedAt, players, picks));
    }

    @Override
    @Transactional
    public void save(ValueSnapshot snapshot) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO value_snapshot (source, format_key, fetched_at) VALUES (?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, snapshot.source());
            ps.setString(2, snapshot.format().key());
            ps.setTimestamp(3, Timestamp.from(snapshot.fetchedAt()));
            return ps;
        }, keys);
        long id = ((Number) keys.getKeys().get("id")).longValue();
        JdbcBatch.run(jdbc, """
                INSERT INTO player_value (snapshot_id, player_id, name, position, value, redraft_value,
                    overall_rank, position_rank, trend_30_day) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, snapshot.players(), (ps, v) -> {
            ps.setLong(1, id);
            ps.setString(2, v.playerId());
            ps.setString(3, v.name());
            ps.setString(4, v.position().name());
            ps.setInt(5, v.value());
            ps.setInt(6, v.redraftValue());
            ps.setInt(7, v.overallRank());
            ps.setInt(8, v.positionRank());
            ps.setInt(9, v.trend30Day());
        });
        JdbcBatch.run(jdbc, """
                INSERT INTO pick_value (snapshot_id, label, season, round, tier, slot, value)
                VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, snapshot.picks(), (ps, p) -> {
            ps.setLong(1, id);
            ps.setString(2, p.label());
            ps.setInt(3, p.season());
            ps.setInt(4, p.round());
            ps.setString(5, p.tier().name());
            ps.setObject(6, p.slot(), Types.SMALLINT);
            ps.setInt(7, p.value());
        });
    }

    @Override
    public int deleteOlderThan(String source, ValueFormat format, Instant cutoff) {
        return jdbc.update("""
                DELETE FROM value_snapshot
                WHERE source = ? AND format_key = ? AND fetched_at < ?
                  AND id <> (SELECT id FROM value_snapshot WHERE source = ? AND format_key = ?
                             ORDER BY fetched_at DESC LIMIT 1)
                """, source, format.key(), Timestamp.from(cutoff), source, format.key());
    }
}
