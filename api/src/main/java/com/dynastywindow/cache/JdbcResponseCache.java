package com.dynastywindow.cache;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcResponseCache implements ResponseCache {

    private final JdbcTemplate jdbc;

    public JdbcResponseCache(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Entry> get(String key) {
        return jdbc.query("SELECT body::text, fetched_at FROM upstream_cache WHERE cache_key = ?",
                (rs, n) -> new Entry(rs.getString(1), rs.getTimestamp(2).toInstant()), key)
                .stream().findFirst();
    }

    @Override
    public void put(String key, String body, Instant fetchedAt) {
        jdbc.update("""
                INSERT INTO upstream_cache (cache_key, body, fetched_at) VALUES (?, ?::jsonb, ?)
                ON CONFLICT (cache_key) DO UPDATE SET body = EXCLUDED.body, fetched_at = EXCLUDED.fetched_at
                """, key, body, Timestamp.from(fetchedAt));
    }
}
