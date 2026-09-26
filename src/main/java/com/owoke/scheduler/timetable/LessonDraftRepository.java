package com.owoke.scheduler.timetable;

import java.time.DayOfWeek;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LessonDraftRepository {
    private final JdbcTemplate jdbc;

    public LessonDraftRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(long userId, LessonDraft draft) {
        jdbc.update("""
                INSERT INTO lesson_draft (telegram_user_id, day_of_week, week_type)
                VALUES (?, ?, ?)
                ON CONFLICT(telegram_user_id) DO UPDATE SET
                    day_of_week = excluded.day_of_week,
                    week_type = excluded.week_type
                """, userId, draft.dayOfWeek().getValue(), draft.weekType().name());
    }

    public Optional<LessonDraft> findByUserId(long userId) {
        return jdbc.query("""
                SELECT day_of_week, week_type
                FROM lesson_draft
                WHERE telegram_user_id = ?
                """, (rs, rowNum) -> new LessonDraft(
                DayOfWeek.of(rs.getInt("day_of_week")),
                WeekType.valueOf(rs.getString("week_type"))), userId)
                .stream().findFirst();
    }

    public void delete(long userId) {
        jdbc.update("DELETE FROM lesson_draft WHERE telegram_user_id = ?", userId);
    }
}
