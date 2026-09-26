package com.owoke.scheduler.commute;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CommuteRepository {
    private final JdbcTemplate jdbc;

    public CommuteRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<CommuteTrip> active(long userId) {
        return jdbc.query("""
                SELECT id, departed_at, trolley_at, metro_at, arrived_at
                FROM commute_trip WHERE user_id = ? AND arrived_at IS NULL
                ORDER BY id DESC LIMIT 1
                """, this::mapTrip, userId).stream().findFirst();
    }

    public void abandon(long tripId, long userId) {
        jdbc.update("DELETE FROM commute_trip WHERE id = ? AND user_id = ? AND arrived_at IS NULL",
                tripId, userId);
    }

    public void start(long userId, Instant now) {
        jdbc.update("INSERT INTO commute_trip (user_id, departed_at) VALUES (?, ?)",
                userId, now.toString());
    }

    public boolean mark(long userId, long tripId, String column, Instant now) {
        // Имя столбца нельзя подставлять из пользовательского текста: допускаем только два этапа.
        if (!"trolley_at".equals(column) && !"metro_at".equals(column)) {
            throw new IllegalArgumentException("Неизвестная отметка поездки");
        }
        return jdbc.update("UPDATE commute_trip SET " + column + " = ? "
                + "WHERE id = ? AND user_id = ? AND arrived_at IS NULL AND "
                + column + " IS NULL", now.toString(), tripId, userId) == 1;
    }

    public void finish(long userId, long tripId, Instant now, long durationSeconds) {
        jdbc.update("""
                UPDATE commute_trip SET arrived_at = ?, duration_seconds = ?
                WHERE id = ? AND user_id = ? AND arrived_at IS NULL
                """, now.toString(), durationSeconds, tripId, userId);
    }

    public List<Long> recentDurations(long userId) {
        return jdbc.query("""
                SELECT duration_seconds FROM commute_trip
                WHERE user_id = ? AND duration_seconds BETWEEN 300 AND 14400
                ORDER BY id DESC LIMIT 20
                """, (rs, rowNum) -> rs.getLong(1), userId);
    }

    private CommuteTrip mapTrip(ResultSet rs, int rowNum) throws SQLException {
        return new CommuteTrip(rs.getLong("id"), Instant.parse(rs.getString("departed_at")),
                parseInstant(rs.getString("trolley_at")),
                parseInstant(rs.getString("metro_at")),
                parseInstant(rs.getString("arrived_at")));
    }

    private Instant parseInstant(String value) {
        return value == null ? null : Instant.parse(value);
    }
}
