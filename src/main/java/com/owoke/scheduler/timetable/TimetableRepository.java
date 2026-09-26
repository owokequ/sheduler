package com.owoke.scheduler.timetable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TimetableRepository {
    private final JdbcTemplate jdbc;

    public TimetableRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Long> findOwnerId(long userId) {
        return jdbc.query("SELECT owner_user_id FROM timetable_access WHERE user_id = ?",
                (rs, rowNum) -> rs.getLong(1), userId).stream().findFirst();
    }

    public void registerOwner(long userId, String displayName, LocalDate firstMonday) {
        jdbc.update("""
                INSERT INTO timetable_owner (user_id, display_name, semester_monday)
                VALUES (?, ?, ?)
                """, userId, displayName, firstMonday.toString());
        jdbc.update("INSERT INTO timetable_access (user_id, owner_user_id) VALUES (?, ?)",
                userId, userId);
    }

    public LocalDate findSemesterStart(long ownerId) {
        return jdbc.queryForObject(
                "SELECT semester_monday FROM timetable_owner WHERE user_id = ?",
                (rs, rowNum) -> LocalDate.parse(rs.getString(1)), ownerId);
    }

    public void saveSemesterStart(long ownerId, LocalDate firstMonday) {
        jdbc.update("UPDATE timetable_owner SET semester_monday = ? WHERE user_id = ?",
                firstMonday.toString(), ownerId);
    }

    public WeekMode findWeekMode(long ownerId) {
        return jdbc.queryForObject(
                "SELECT week_mode FROM timetable_owner WHERE user_id = ?",
                (rs, rowNum) -> WeekMode.valueOf(rs.getString(1)), ownerId);
    }

    public void saveWeekMode(long ownerId, WeekMode mode) {
        jdbc.update("UPDATE timetable_owner SET week_mode = ? WHERE user_id = ?",
                mode.name(), ownerId);
    }

    public boolean hasVariableLessons(long ownerId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM lesson
                WHERE owner_user_id = ?
                  AND (week_type <> 'EVERY' OR parity <> 'EVERY'
                       OR first_week <> 1 OR last_week <> 18)
                """, Integer.class, ownerId);
        return count != null && count > 0;
    }

    public List<Lesson> findLessons(long ownerId, DayOfWeek day, WeekType activeWeek,
            long semesterWeek) {
        return jdbc.query("""
                SELECT id, day_of_week, week_type, start_time, end_time, subject, room,
                       first_week, last_week, parity
                FROM lesson
                WHERE owner_user_id = ? AND day_of_week = ?
                  AND week_type IN ('EVERY', ?)
                  AND first_week <= ? AND last_week >= ?
                  AND parity IN ('EVERY', ?)
                ORDER BY start_time
                """,
                this::mapLesson,
                ownerId, day.getValue(), activeWeek.name(), semesterWeek, semesterWeek,
                semesterWeek % 2 == 0 ? "EVEN" : "ODD");
    }

    public List<Lesson> findCommonLessons(long ownerId, DayOfWeek day) {
        return jdbc.query("""
                SELECT id, day_of_week, week_type, start_time, end_time, subject, room,
                       first_week, last_week, parity
                FROM lesson
                WHERE owner_user_id = ? AND day_of_week = ?
                  AND week_type = 'EVERY' AND parity = 'EVERY'
                ORDER BY start_time
                """, this::mapLesson, ownerId, day.getValue());
    }

    public List<Lesson> findAllForDay(long ownerId, DayOfWeek day) {
        return jdbc.query("""
                SELECT id, day_of_week, week_type, start_time, end_time, subject, room,
                       first_week, last_week, parity
                FROM lesson
                WHERE owner_user_id = ? AND day_of_week = ?
                ORDER BY start_time, week_type
                """, this::mapLesson, ownerId, day.getValue());
    }

    public Optional<Lesson> findById(long ownerId, long id) {
        return jdbc.query("""
                SELECT id, day_of_week, week_type, start_time, end_time, subject, room,
                       first_week, last_week, parity
                FROM lesson
                WHERE owner_user_id = ? AND id = ?
                """, this::mapLesson, ownerId, id).stream().findFirst();
    }

    public void insertLesson(long ownerId, DayOfWeek day, WeekType weekType, LocalTime startTime,
            LocalTime endTime, String subject, String room) {
        jdbc.update("""
                INSERT INTO lesson (owner_user_id, day_of_week, week_type, start_time, end_time,
                                    subject, room)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, ownerId, day.getValue(), weekType.name(), startTime.toString(),
                endTime.toString(), subject, room);
    }

    public boolean deleteLesson(long ownerId, long id) {
        return jdbc.update("DELETE FROM lesson WHERE owner_user_id = ? AND id = ?",
                ownerId, id) == 1;
    }

    private Lesson mapLesson(ResultSet rs, int rowNum) throws SQLException {
        return new Lesson(
                rs.getLong("id"),
                DayOfWeek.of(rs.getInt("day_of_week")),
                WeekType.valueOf(rs.getString("week_type")),
                LocalTime.parse(rs.getString("start_time")),
                LocalTime.parse(rs.getString("end_time")),
                rs.getString("subject"),
                rs.getString("room"),
                rs.getInt("first_week"),
                rs.getInt("last_week"),
                WeekParity.valueOf(rs.getString("parity")));
    }
}
