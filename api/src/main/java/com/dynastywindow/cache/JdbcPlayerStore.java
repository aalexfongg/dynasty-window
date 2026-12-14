package com.dynastywindow.cache;

import com.dynastywindow.domain.Player;
import com.dynastywindow.domain.Position;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcPlayerStore implements PlayerStore {

    private final JdbcTemplate jdbc;

    public JdbcPlayerStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Player> loadAll() {
        Map<String, Player> players = new HashMap<>();
        jdbc.query("SELECT player_id, full_name, position, team, birth_date, age, years_exp, status FROM player",
                rs -> {
                    Player p = map(rs);
                    players.put(p.id(), p);
                });
        return players;
    }

    @Override
    @Transactional
    public void upsertAll(Collection<Player> players, Instant fetchedAt) {
        Timestamp ts = Timestamp.from(fetchedAt);
        JdbcBatch.run(jdbc, """
                    INSERT INTO player (player_id, full_name, position, team, birth_date, age, years_exp, status, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (player_id) DO UPDATE SET
                        full_name = EXCLUDED.full_name, position = EXCLUDED.position, team = EXCLUDED.team,
                        birth_date = EXCLUDED.birth_date, age = EXCLUDED.age, years_exp = EXCLUDED.years_exp,
                        status = EXCLUDED.status, updated_at = EXCLUDED.updated_at
                    """, new ArrayList<>(players), (ps, p) -> {
            ps.setString(1, p.id());
            ps.setString(2, p.fullName());
            ps.setString(3, p.position().name());
            ps.setString(4, p.team());
            ps.setObject(5, p.birthDate() == null ? null : Date.valueOf(p.birthDate()), Types.DATE);
            ps.setObject(6, p.age(), Types.SMALLINT);
            ps.setObject(7, p.yearsExperience(), Types.SMALLINT);
            ps.setString(8, p.status());
            ps.setTimestamp(9, ts);
        });
    }

    private static Player map(ResultSet rs) throws SQLException {
        Date birth = rs.getDate("birth_date");
        return new Player(
                rs.getString("player_id"),
                rs.getString("full_name"),
                Position.parse(rs.getString("position")),
                rs.getString("team"),
                birth == null ? null : birth.toLocalDate(),
                rs.getObject("age", Integer.class),
                rs.getObject("years_exp", Integer.class),
                rs.getString("status"));
    }
}
