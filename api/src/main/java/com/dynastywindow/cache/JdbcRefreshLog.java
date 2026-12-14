package com.dynastywindow.cache;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRefreshLog implements RefreshLog {

    private static final String COLUMNS = "source, refreshed_at, last_attempt_at, status, detail";

    private final JdbcTemplate jdbc;

    public JdbcRefreshLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Status> get(String source) {
        return jdbc.query("SELECT " + COLUMNS + " FROM data_refresh WHERE source = ?", (rs, n) -> map(rs), source)
                .stream().findFirst();
    }

    @Override
    public List<Status> all() {
        return jdbc.query("SELECT " + COLUMNS + " FROM data_refresh ORDER BY source", (rs, n) -> map(rs));
    }

    @Override
    public void recordSuccess(String source, Instant at) {
        Timestamp ts = Timestamp.from(at);
        jdbc.update("""
                INSERT INTO data_refresh (source, refreshed_at, last_attempt_at, status, detail)
                VALUES (?, ?, ?, 'SUCCESS', NULL)
                ON CONFLICT (source) DO UPDATE SET refreshed_at = EXCLUDED.refreshed_at,
                    last_attempt_at = EXCLUDED.last_attempt_at, status = 'SUCCESS', detail = NULL
                """, source, ts, ts);
    }

    @Override
    public void recordFailure(String source, Instant at, String detail) {
        jdbc.update("""
                INSERT INTO data_refresh (source, refreshed_at, last_attempt_at, status, detail)
                VALUES (?, NULL, ?, 'FAILED', ?)
                ON CONFLICT (source) DO UPDATE SET last_attempt_at = EXCLUDED.last_attempt_at,
                    status = 'FAILED', detail = EXCLUDED.detail
                """, source, Timestamp.from(at), detail);
    }

    private static Status map(ResultSet rs) throws SQLException {
        Timestamp success = rs.getTimestamp("refreshed_at");
        Timestamp attempt = rs.getTimestamp("last_attempt_at");
        return new Status(rs.getString("source"),
                success == null ? null : success.toInstant(),
                attempt == null ? null : attempt.toInstant(),
                "SUCCESS".equals(rs.getString("status")),
                rs.getString("detail"));
    }
}
