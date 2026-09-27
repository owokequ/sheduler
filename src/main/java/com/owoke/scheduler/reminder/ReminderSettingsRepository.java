package com.owoke.scheduler.reminder;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ReminderSettingsRepository {
    private final JdbcTemplate jdbc;

    public ReminderSettingsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ReminderSettings get(long userId) {
        // Настройки создаются лениво: для нового пользователя работают значения по умолчанию.
        jdbc.update("INSERT OR IGNORE INTO reminder_settings (user_id) VALUES (?)", userId);
        return jdbc.queryForObject("""
                SELECT user_id, enabled, lead_minutes, buffer_minutes, estimate_minutes,
                       last_sent_date FROM reminder_settings WHERE user_id = ?
                """, this::map, userId);
    }

    public List<ReminderSettings> enabled() {
        return jdbc.query("""
                SELECT r.user_id, r.enabled, r.lead_minutes, r.buffer_minutes,
                       r.estimate_minutes, r.last_sent_date
                FROM reminder_settings r
                JOIN timetable_access a ON a.user_id = r.user_id
                WHERE r.enabled = 1
                """, this::map);
    }

    public void setEnabled(long userId, boolean enabled) {
        get(userId);
        jdbc.update("UPDATE reminder_settings SET enabled = ? WHERE user_id = ?", enabled, userId);
    }

    public Optional<LocalTime> dayTime(long userId, DayOfWeek day) {
        return jdbc.query("""
                SELECT send_time FROM reminder_day_time
                WHERE user_id = ? AND day_of_week = ?
                """, (rs, rowNum) -> LocalTime.parse(rs.getString(1)),
                userId, day.getValue()).stream().findFirst();
    }

    public void setDayTime(long userId, DayOfWeek day, LocalTime time) {
        get(userId);
        jdbc.update("""
                INSERT INTO reminder_day_time (user_id, day_of_week, send_time)
                VALUES (?, ?, ?)
                ON CONFLICT(user_id, day_of_week) DO UPDATE SET send_time = excluded.send_time
                """, userId, day.getValue(), time.toString());
    }

    public void clearDayTime(long userId, DayOfWeek day) {
        jdbc.update("DELETE FROM reminder_day_time WHERE user_id = ? AND day_of_week = ?",
                userId, day.getValue());
    }

    public void setBuffer(long userId, int minutes) {
        get(userId);
        jdbc.update("UPDATE reminder_settings SET buffer_minutes = ? WHERE user_id = ?",
                minutes, userId);
    }

    public void setLead(long userId, int minutes) {
        get(userId);
        jdbc.update("UPDATE reminder_settings SET lead_minutes = ? WHERE user_id = ?",
                minutes, userId);
    }

    public void setEstimate(long userId, int minutes) {
        get(userId);
        jdbc.update("UPDATE reminder_settings SET estimate_minutes = ? WHERE user_id = ?",
                minutes, userId);
    }

    public boolean wasSent(long userId, long scheduleId, LocalDate date,
            ReminderKind kind) {
        Integer sent = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM reminder_delivery
                              WHERE user_id = ? AND schedule_id = ? AND schedule_date = ?
                                AND kind = ?)
                """, Integer.class, userId, scheduleId, date.toString(), kind.name());
        return sent != null && sent != 0;
    }

    @Transactional
    public void markSent(long userId, long scheduleId, LocalDate date,
            ReminderKind kind) {
        String scheduleDate = date.toString();
        jdbc.update("""
                INSERT OR IGNORE INTO reminder_delivery (user_id, schedule_id, schedule_date, kind)
                VALUES (?, ?, ?, ?)
                """, userId, scheduleId, scheduleDate, kind.name());
        // Совместимость с существующим полем: оно хранит максимальную дату расписания.
        jdbc.update("""
                UPDATE reminder_settings
                SET last_sent_date = CASE WHEN last_sent_date IS NULL OR last_sent_date < ?
                                          THEN ? ELSE last_sent_date END
                WHERE user_id = ?
                """, scheduleDate, scheduleDate, userId);
    }

    /** Совместимость с прежним API для текущего активного расписания. */
    public boolean wasSent(long userId, LocalDate date) {
        Long scheduleId = jdbc.queryForObject("""
                SELECT active_schedule_id FROM timetable_access WHERE user_id = ?
                """, Long.class, userId);
        return wasSent(userId, scheduleId, date, ReminderKind.CLASS);
    }

    /** Совместимость с прежним API для текущего активного расписания. */
    public void markSent(long userId, LocalDate date) {
        Long scheduleId = jdbc.queryForObject("""
                SELECT active_schedule_id FROM timetable_access WHERE user_id = ?
                """, Long.class, userId);
        markSent(userId, scheduleId, date, ReminderKind.CLASS);
    }

    private ReminderSettings map(ResultSet rs, int rowNum) throws SQLException {
        String sent = rs.getString("last_sent_date");
        int estimate = rs.getInt("estimate_minutes");
        Integer estimateMinutes = rs.wasNull() ? null : estimate;
        return new ReminderSettings(rs.getLong("user_id"), rs.getBoolean("enabled"),
                rs.getInt("lead_minutes"), rs.getInt("buffer_minutes"),
                estimateMinutes, sent == null ? null : LocalDate.parse(sent));
    }
}
