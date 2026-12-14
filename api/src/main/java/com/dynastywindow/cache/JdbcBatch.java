package com.dynastywindow.cache;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;

/** Runs one statement over a list of items in JDBC batches. */
final class JdbcBatch {

    static final int SIZE = 1000;

    @FunctionalInterface
    interface Binder<T> {
        void bind(PreparedStatement ps, T item) throws SQLException;
    }

    private JdbcBatch() {}

    static <T> void run(JdbcTemplate jdbc, String sql, List<T> items, Binder<T> binder) {
        for (int start = 0; start < items.size(); start += SIZE) {
            List<T> chunk = items.subList(start, Math.min(items.size(), start + SIZE));
            jdbc.batchUpdate(sql, new BatchPreparedStatementSetter() {
                @Override
                public void setValues(PreparedStatement ps, int i) throws SQLException {
                    binder.bind(ps, chunk.get(i));
                }

                @Override
                public int getBatchSize() {
                    return chunk.size();
                }
            });
        }
    }
}
