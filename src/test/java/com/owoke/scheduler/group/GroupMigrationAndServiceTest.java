package com.owoke.scheduler.group;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import com.owoke.scheduler.timetable.TimetableRepository;
import com.owoke.scheduler.timetable.TimetableService;
import com.owoke.scheduler.timetable.LessonDraftRepository;
import com.owoke.scheduler.timetable.WeekResolver;
import com.owoke.scheduler.telegram.TelegramApiClient;

class GroupMigrationAndServiceTest {
    private static final long OWNER = 5431058240L;
    @TempDir Path directory;

    @Test
    void legacyViewersBecomeMembersAndOwnerRetainsPersonalCopy() {
        String url = "jdbc:sqlite:" + directory.resolve("legacy.db");
        migrate(url, "15");
        JdbcTemplate jdbc = jdbc(url);
        jdbc.update("INSERT INTO timetable_access(user_id,owner_user_id) VALUES(?,?)", 100L, OWNER);
        jdbc.update("INSERT INTO timetable_access(user_id,owner_user_id) VALUES(?,?)", 102L, OWNER);
        jdbc.update("INSERT INTO reminder_settings(user_id,enabled) VALUES(?,1)", 100L);
        jdbc.update("INSERT INTO commute_trip(user_id,departed_at) VALUES(?,?)", 100L, "2026-09-27T07:00:00");
        jdbc.update("INSERT INTO reminder_delivery(user_id,schedule_date) VALUES(?,?)", 100L, "2026-09-27");
        migrate(url, null);

        GroupService groups = new GroupService(jdbc);
        GroupInfo group = groups.groupForUser(100L).orElseThrow();
        assertEquals(OWNER, group.ownerUserId());
        assertNull(group.inviteToken());
        assertEquals(3, groups.members(OWNER).size());
        assertEquals(Role.MEMBER, groups.members(OWNER).stream()
                .filter(m -> m.userId() == 100L).findFirst().orElseThrow().role());
        long ownerPersonal = jdbc.queryForObject("SELECT personal_schedule_id FROM timetable_access WHERE user_id=?", Long.class, OWNER);
        long viewerPersonal = jdbc.queryForObject("SELECT personal_schedule_id FROM timetable_access WHERE user_id=100", Long.class);
        long secondViewerPersonal = jdbc.queryForObject("SELECT personal_schedule_id FROM timetable_access WHERE user_id=102", Long.class);
        assertNotEquals(viewerPersonal, secondViewerPersonal);
        assertNotEquals(ownerPersonal, group.scheduleId());
        assertEquals(jdbc.queryForObject("SELECT COUNT(*) FROM lesson WHERE schedule_id=?", Integer.class, group.scheduleId()),
                jdbc.queryForObject("SELECT COUNT(*) FROM lesson WHERE schedule_id=?", Integer.class, ownerPersonal));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM commute_trip WHERE user_id=100", Integer.class));
        assertEquals(group.scheduleId(), jdbc.queryForObject("SELECT schedule_id FROM reminder_delivery WHERE user_id=100", Long.class));
        assertTrue(jdbc.queryForList("PRAGMA foreign_key_check").isEmpty());
        groups.leave(100L);
        assertTrue(groups.groupForUser(100L).isEmpty());
    }

    @Test
    void requestApprovalSwitchesScheduleAndKeepsPersonalScheduleAndSettings() {
        String url = "jdbc:sqlite:" + directory.resolve("fresh.db");
        migrate(url, null);
        JdbcTemplate jdbc = jdbc(url);
        TimetableRepository timetable = new TimetableRepository(jdbc);
        timetable.registerOwner(101L, "Студент", java.time.LocalDate.of(2026, 8, 31));
        jdbc.update("INSERT INTO reminder_settings(user_id,enabled) VALUES(?,1)", 101L);
        GroupService groups = new GroupService(jdbc);
        GroupInfo group = groups.createGroup(OWNER, "ИКБО", ZoneId.of("Europe/Moscow"));
        long personal = jdbc.queryForObject("SELECT personal_schedule_id FROM timetable_access WHERE user_id=101", Long.class);
        JoinRequest request = groups.requestJoin(101L, group.inviteToken());
        assertEquals(personal, jdbc.queryForObject("SELECT active_schedule_id FROM timetable_access WHERE user_id=101", Long.class));
        jdbc.update("INSERT INTO lesson_draft(telegram_user_id,day_of_week,week_type) VALUES(101,1,'EVERY')");
        groups.approve(OWNER, request.id());
        assertEquals(group.scheduleId(), jdbc.queryForObject("SELECT active_schedule_id FROM timetable_access WHERE user_id=101", Long.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM lesson_draft WHERE telegram_user_id=101", Integer.class));
        assertThrows(IllegalStateException.class, () -> groups.approve(OWNER, request.id()));
        assertFalse(timetable.canEdit(101L));
        groups.setRole(OWNER, 101L, Role.EDITOR);
        assertTrue(timetable.canEdit(101L));
        groups.kick(OWNER, 101L);
        assertEquals(personal, jdbc.queryForObject("SELECT active_schedule_id FROM timetable_access WHERE user_id=101", Long.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM reminder_settings WHERE user_id=101", Integer.class));
    }

    @Test
    void joinRequestsExposeSavedNameAndNotifyOwnerWithoutRawId() {
        String url = "jdbc:sqlite:" + directory.resolve("request-names.db");
        migrate(url, null);
        JdbcTemplate jdbc = jdbc(url);
        new TimetableRepository(jdbc).registerOwner(101L, "Лиза", LocalDate.of(2026, 8, 31));
        GroupService groups = new GroupService(jdbc);
        GroupInfo group = groups.createGroup(OWNER, "ИКБО", ZoneId.of("Europe/Moscow"));

        JoinRequest request = groups.requestJoin(101L, group.inviteToken());

        assertEquals("Лиза", request.displayName());
        assertEquals("Лиза", groups.pendingForUser(101L).orElseThrow().displayName());
        assertEquals("Лиза", groups.pendingRequests(OWNER).getFirst().displayName());
        assertEquals("Заявка в группу «ИКБО»: Лиза.", jdbc.queryForObject(
                "SELECT message FROM group_notification_outbox WHERE callback_approve=?", String.class,
                "grp:a:" + request.id()));
    }

    @Test
    void migratedViewerWithoutOwnerRecordCanStillRequestAnotherGroup() {
        String url = "jdbc:sqlite:" + directory.resolve("legacy-viewer-request.db");
        migrate(url, "15");
        JdbcTemplate jdbc = jdbc(url);
        jdbc.update("INSERT INTO timetable_access(user_id,owner_user_id) VALUES(?,?)", 100L, OWNER);
        migrate(url, null);
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM timetable_owner WHERE user_id=100", Integer.class));
        new TimetableRepository(jdbc).registerOwner(101L, "Новый староста", LocalDate.of(2026, 8, 31));
        GroupService groups = new GroupService(jdbc);
        GroupInfo group = groups.createGroup(101L, "Другая группа", ZoneId.of("Europe/Moscow"));

        JoinRequest request = groups.requestJoin(100L, group.inviteToken());

        assertNull(request.displayName());
        assertNull(groups.pendingRequests(101L).getFirst().displayName());
        assertEquals("Заявка в группу «Другая группа»: Пользователь.", notification(jdbc, request.id()));
    }

    @Test
    void newNamesakeRequestNotificationAddsOnlyThatUsersId() {
        String url = "jdbc:sqlite:" + directory.resolve("namesakes.db");
        migrate(url, null);
        JdbcTemplate jdbc = jdbc(url);
        TimetableRepository timetable = new TimetableRepository(jdbc);
        timetable.registerOwner(101L, "Лиза", LocalDate.of(2026, 8, 31));
        timetable.registerOwner(102L, "  лИза  ", LocalDate.of(2026, 8, 31));
        timetable.registerOwner(103L, "Игорь", LocalDate.of(2026, 8, 31));
        timetable.registerOwner(104L, "Пользователь 104", LocalDate.of(2026, 8, 31));
        timetable.registerOwner(105L, "  ", LocalDate.of(2026, 8, 31));
        GroupService groups = new GroupService(jdbc);
        GroupInfo group = groups.createGroup(OWNER, "ИКБО", ZoneId.of("Europe/Moscow"));

        JoinRequest first = groups.requestJoin(101L, group.inviteToken());
        JoinRequest namesake = groups.requestJoin(102L, group.inviteToken());
        JoinRequest unique = groups.requestJoin(103L, group.inviteToken());
        JoinRequest placeholder = groups.requestJoin(104L, group.inviteToken());
        JoinRequest blank = groups.requestJoin(105L, group.inviteToken());

        assertEquals("Заявка в группу «ИКБО»: Лиза.", notification(jdbc, first.id()));
        assertEquals("Заявка в группу «ИКБО»: лИза (102).", notification(jdbc, namesake.id()));
        assertEquals("Заявка в группу «ИКБО»: Игорь.", notification(jdbc, unique.id()));
        assertEquals("Заявка в группу «ИКБО»: Пользователь.", notification(jdbc, placeholder.id()));
        assertEquals("Заявка в группу «ИКБО»: Пользователь (105).", notification(jdbc, blank.id()));
        assertEquals("Пользователь", GroupDisplayNames.base("Пользователь 103", 103L));
        assertEquals("Пользователь", GroupDisplayNames.base("  пОлЬзОвАтЕлЬ   999  ", 103L));
        assertEquals("Пользователь (103)", GroupDisplayNames.label("Пользователь 103", 103L, true));
        assertEquals(GroupDisplayNames.key("  Лиза  ", 101L), GroupDisplayNames.key("лиза", 102L));
    }

    @Test
    void transferArchiveRestoreAndInviteRotationPreserveRolesAndSnapshots() {
        String url = "jdbc:sqlite:" + directory.resolve("lifecycle.db");
        migrate(url, null);
        JdbcTemplate jdbc = jdbc(url);
        TimetableRepository timetable = new TimetableRepository(jdbc);
        timetable.registerOwner(101L, "Студент", java.time.LocalDate.of(2026, 8, 31));
        GroupService groups = new GroupService(jdbc);
        GroupInfo group = groups.createGroup(OWNER, "ИКБО", ZoneId.of("Europe/Moscow"));
        groups.approve(OWNER, groups.requestJoin(101L, group.inviteToken()).id());
        String oldToken = group.inviteToken();
        groups.transfer(OWNER, 101L);
        assertEquals(101L, groups.groupForUser(OWNER).orElseThrow().ownerUserId());
        assertFalse(timetable.canEdit(OWNER));
        assertTrue(timetable.canEdit(101L));
        groups.archive(101L);
        assertTrue(groups.groupForUser(OWNER).isEmpty());
        assertTrue(groups.groupForUser(101L).isEmpty());
        assertTrue(groups.ownedGroup(101L).orElseThrow().archived());
        GroupInfo restored = groups.restore(101L);
        assertNotEquals(oldToken, restored.inviteToken());
        assertEquals(1, groups.members(101L).size());
        assertThrows(IllegalArgumentException.class, () -> groups.requestJoin(OWNER, oldToken));
        assertTrue(jdbc.queryForList("PRAGMA foreign_key_check").isEmpty());
    }

    @Test
    void ownerCanRestoreEitherOfSeveralArchivedGroupsById() {
        String url = "jdbc:sqlite:" + directory.resolve("archives.db");
        migrate(url, null);
        JdbcTemplate jdbc = jdbc(url);
        TimetableRepository timetable = new TimetableRepository(jdbc);
        timetable.registerOwner(101L, "Другой", java.time.LocalDate.of(2026, 8, 31));
        GroupService groups = new GroupService(jdbc);
        GroupInfo first = groups.createGroup(OWNER, "Первая", ZoneId.of("Europe/Moscow"));
        groups.archive(OWNER);
        GroupInfo second = groups.createGroup(OWNER, "Вторая", ZoneId.of("Europe/Moscow"));
        groups.archive(OWNER);

        assertEquals(List.of(second.id(), first.id()), groups.archivedGroups(OWNER).stream()
                .map(GroupInfo::id).toList());
        assertThrows(IllegalStateException.class, () -> groups.restore(101L, first.id()));
        assertEquals(first.id(), groups.restore(OWNER, first.id()).id());
        assertEquals(first.id(), groups.groupForUser(OWNER).orElseThrow().id());
        assertThrows(IllegalStateException.class, () -> groups.restore(OWNER, second.id()));
        groups.archive(OWNER);
        assertEquals(second.id(), groups.restore(OWNER, second.id()).id());
    }

    @Test
    void skippedGroupTimeDisplaysFirstValidMinuteInPersonalZone() {
        String url = "jdbc:sqlite:" + directory.resolve("dst.db");
        migrate(url, null);
        JdbcTemplate jdbc = jdbc(url);
        GroupService groups = new GroupService(jdbc);
        GroupInfo group = groups.createGroup(OWNER, "Берлин", ZoneId.of("Europe/Berlin"));
        groups.setUserZone(OWNER, ZoneId.of("UTC"));
        jdbc.update("UPDATE schedule SET week_mode='COMMON' WHERE id=?", group.scheduleId());
        jdbc.update("""
                INSERT INTO lesson(schedule_id,day_of_week,week_type,start_time,end_time,subject)
                VALUES (?,7,'EVERY','02:30','03:30','Пара DST')
                """, group.scheduleId());
        TimetableService timetable = new TimetableService(new TimetableRepository(jdbc),
                new LessonDraftRepository(jdbc), new WeekResolver(), groups);
        assertTrue(timetable.describeDay(OWNER, LocalDate.of(2026, 3, 29))
                .contains("Местное время: 29.03.2026 01:00–01:30"));
    }

    @Test
    void transientTelegramFailureKeepsOutboxEventAfterManyAttempts() throws Exception {
        String url = "jdbc:sqlite:" + directory.resolve("outbox.db");
        migrate(url, null);
        JdbcTemplate jdbc = jdbc(url);
        jdbc.update("INSERT INTO group_notification_outbox(recipient_user_id,message) VALUES(?,?)", OWNER, "Заявка");
        TelegramApiClient telegram = mock(TelegramApiClient.class);
        when(telegram.sendMessage(anyLong(), anyString(), nullable(Map.class)))
                .thenThrow(new IOException("Сеть недоступна"));
        GroupNotificationRunner runner = new GroupNotificationRunner(jdbc, telegram);
        for (int attempt = 0; attempt < 10; attempt++) {
            runner.deliver();
            jdbc.update("UPDATE group_notification_outbox SET next_attempt_at='2000-01-01' WHERE id=1");
        }
        assertEquals(10, jdbc.queryForObject("SELECT attempts FROM group_notification_outbox WHERE id=1", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT terminal FROM group_notification_outbox WHERE id=1", Integer.class));
    }

    private JdbcTemplate jdbc(String url) { return new JdbcTemplate(new DriverManagerDataSource(url)); }

    private String notification(JdbcTemplate jdbc, long requestId) {
        return jdbc.queryForObject("SELECT message FROM group_notification_outbox WHERE callback_approve=?",
                String.class, "grp:a:" + requestId);
    }

    private void migrate(String url, String target) {
        var config = Flyway.configure().dataSource(url, "", "").locations("classpath:db/migration");
        if (target != null) config.target(target);
        config.load().migrate();
    }
}
