package com.owoke.scheduler.reminder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class ReminderDeliveryMigrationTest {
    private static final long USER_ID = 5431058240L;
    @TempDir Path directory;

    @Test
    void freshDatabaseRecordsEachScheduleDateIndependently() {
        String url = "jdbc:sqlite:" + directory.resolve("fresh.db");
        migrate(url, null);
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url));
        ReminderSettingsRepository repository = new ReminderSettingsRepository(jdbc);
        LocalDate sunday = LocalDate.of(2026, 9, 27);
        LocalDate monday = sunday.plusDays(1);

        assertFalse(repository.wasSent(USER_ID, sunday));
        assertFalse(repository.wasSent(USER_ID, monday));
        repository.markSent(USER_ID, monday);
        assertTrue(repository.wasSent(USER_ID, monday));
        assertFalse(repository.wasSent(USER_ID, sunday));
        repository.markSent(USER_ID, sunday);
        assertTrue(repository.wasSent(USER_ID, sunday));
        assertTrue(repository.wasSent(USER_ID, monday));
        repository.markSent(USER_ID, monday);
        assertTrue(repository.wasSent(USER_ID, monday));
    }

    @Test
    void migrationCopiesLegacyLastSentDate() {
        String url = "jdbc:sqlite:" + directory.resolve("legacy.db");
        migrate(url, "14");
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url));
        jdbc.update("""
                INSERT INTO reminder_settings (user_id, last_sent_date)
                VALUES (?, ?)
                ON CONFLICT(user_id) DO UPDATE SET last_sent_date = excluded.last_sent_date
                """, USER_ID, "2026-09-28");

        migrate(url, null);
        ReminderSettingsRepository repository = new ReminderSettingsRepository(jdbc);
        assertTrue(repository.wasSent(USER_ID, LocalDate.of(2026, 9, 28)));
        assertFalse(repository.wasSent(USER_ID, LocalDate.of(2026, 9, 27)));
    }

    @Test
    void deliveryKeySeparatesScheduleAndLocalFreeDay() {
        String url = "jdbc:sqlite:" + directory.resolve("switch.db");
        migrate(url, null);
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url));
        ReminderSettingsRepository repository = new ReminderSettingsRepository(jdbc);
        repository.get(USER_ID);
        long first = jdbc.queryForObject("""
                SELECT active_schedule_id FROM timetable_access WHERE user_id = ?
                """, Long.class, USER_ID);
        jdbc.update("""
                INSERT INTO schedule (semester_monday, week_mode)
                VALUES ('2026-09-28', 'COMMON')
                """);
        long second = jdbc.queryForObject("SELECT MAX(id) FROM schedule", Long.class);
        LocalDate monday = LocalDate.of(2026, 9, 28);

        repository.markSent(USER_ID, first, monday, ReminderKind.CLASS);
        assertTrue(repository.wasSent(USER_ID, first, monday, ReminderKind.CLASS));
        assertFalse(repository.wasSent(USER_ID, first, monday, ReminderKind.FREE));
        assertFalse(repository.wasSent(USER_ID, second, monday, ReminderKind.CLASS));
        repository.markSent(USER_ID, first, monday, ReminderKind.FREE);
        repository.markSent(USER_ID, second, monday, ReminderKind.CLASS);
        assertTrue(repository.wasSent(USER_ID, first, monday, ReminderKind.FREE));
        assertTrue(repository.wasSent(USER_ID, second, monday, ReminderKind.CLASS));
    }

    private void migrate(String url, String target) {
        var config = Flyway.configure().dataSource(url, "", "")
                .locations("classpath:db/migration");
        if (target != null) {
            config.target(target);
        }
        config.load().migrate();
    }
}
