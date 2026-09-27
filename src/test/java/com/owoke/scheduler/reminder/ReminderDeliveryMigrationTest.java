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

    private void migrate(String url, String target) {
        var config = Flyway.configure().dataSource(url, "", "")
                .locations("classpath:db/migration");
        if (target != null) {
            config.target(target);
        }
        config.load().migrate();
    }
}
