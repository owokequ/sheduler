package com.owoke.scheduler.group;

import java.security.SecureRandom;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupService {
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public GroupService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<GroupInfo> groupForUser(long userId) {
        return jdbc.query("""
                SELECT g.id,g.name,g.owner_user_id,g.schedule_id,s.zone_id,g.invite_token,g.archived
                FROM group_space g JOIN schedule s ON s.id=g.schedule_id
                JOIN timetable_access a ON a.active_schedule_id=g.schedule_id
                WHERE a.user_id=? AND g.archived=0
                """, (rs, n) -> info(rs, rs.getLong(3) == userId), userId).stream().findFirst();
    }

    public Optional<GroupInfo> ownedGroup(long userId) {
        return jdbc.query("""
                SELECT g.id,g.name,g.owner_user_id,g.schedule_id,s.zone_id,g.invite_token,g.archived
                FROM group_space g JOIN schedule s ON s.id=g.schedule_id
                WHERE g.owner_user_id=? ORDER BY g.archived, g.id DESC LIMIT 1
                """, (rs, n) -> info(rs, true), userId).stream().findFirst();
    }

    public List<GroupInfo> archivedGroups(long ownerId) {
        return jdbc.query("""
                SELECT g.id,g.name,g.owner_user_id,g.schedule_id,s.zone_id,g.invite_token,g.archived
                FROM group_space g JOIN schedule s ON s.id=g.schedule_id
                WHERE g.owner_user_id=? AND g.archived=1 ORDER BY g.id DESC
                """, (rs, n) -> info(rs, true), ownerId);
    }

    public Optional<JoinRequest> pendingForUser(long userId) {
        return jdbc.query("""
                SELECT r.id,r.group_id,g.name,r.user_id,r.status,o.display_name FROM group_request r
                JOIN group_space g ON g.id=r.group_id
                LEFT JOIN timetable_owner o ON o.user_id=r.user_id
                WHERE r.user_id=? AND r.status='PENDING'
                """, (rs,n) -> request(rs), userId).stream().findFirst();
    }

    public List<JoinRequest> pendingRequests(long ownerId) {
        return jdbc.query("""
                SELECT r.id,r.group_id,g.name,r.user_id,r.status,o.display_name FROM group_request r
                JOIN group_space g ON g.id=r.group_id
                LEFT JOIN timetable_owner o ON o.user_id=r.user_id
                WHERE g.owner_user_id=? AND g.archived=0 AND r.status='PENDING' ORDER BY r.id
                """, (rs,n) -> request(rs), ownerId);
    }

    public List<Member> members(long userId) {
        GroupInfo group = activeGroup(userId);
        return jdbc.query("""
                SELECT m.user_id,m.role,m.change_notifications,
                       COALESCE(o.display_name, 'Пользователь ' || m.user_id)
                FROM group_member m LEFT JOIN timetable_owner o ON o.user_id=m.user_id
                WHERE m.group_id=? ORDER BY m.role,m.user_id
                """, (rs,n) -> new Member(rs.getLong(1), Role.valueOf(rs.getString(2)),
                        rs.getInt(3) != 0, rs.getString(4)), group.id());
    }

    @Transactional
    public GroupInfo createGroup(long userId, String name, ZoneId zone) {
        name = cleanName(name);
        requireUser(userId);
        if (groupForUser(userId).isPresent() || hasActiveOwnedGroup(userId)) {
            throw new IllegalStateException("Сначала выйди из текущей группы.");
        }
        long personal = personalSchedule(userId);
        // The shared schedule keeps the original lesson IDs, so current UI buttons remain valid.
        jdbc.update("INSERT INTO schedule(semester_monday,week_mode,zone_id) SELECT semester_monday,week_mode,? FROM schedule WHERE id=?",
                zone.getId(), personal);
        long shared = jdbc.queryForObject("SELECT MAX(id) FROM schedule", Long.class);
        jdbc.update("UPDATE lesson SET schedule_id=? WHERE schedule_id=?", shared, personal);
        jdbc.update("INSERT INTO lesson(schedule_id,day_of_week,week_type,start_time,end_time,subject,room,first_week,last_week,parity) SELECT ?,day_of_week,week_type,start_time,end_time,subject,room,first_week,last_week,parity FROM lesson WHERE schedule_id=?", personal, shared);
        jdbc.update("INSERT INTO group_space(schedule_id,owner_user_id,name,invite_token) VALUES(?,?,?,?)",
                shared, userId, name, token());
        long groupId = jdbc.queryForObject("SELECT MAX(id) FROM group_space", Long.class);
        jdbc.update("INSERT INTO group_member(group_id,user_id,role) VALUES(?,?,'OWNER')", groupId, userId);
        activateSchedule(userId, shared);
        return ownedGroup(userId).orElseThrow();
    }

    @Transactional
    public JoinRequest requestJoin(long userId, String inviteToken) {
        requireUser(userId);
        if (hasActiveOwnedGroup(userId))
            throw new IllegalStateException("Сначала передай или архивируй свою действующую группу.");
        if (inviteToken == null || !inviteToken.matches("[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Ссылка приглашения недействительна.");
        }
        GroupInfo group = jdbc.query("""
                SELECT g.id,g.name,g.owner_user_id,g.schedule_id,s.zone_id,g.invite_token,g.archived
                FROM group_space g JOIN schedule s ON s.id=g.schedule_id
                WHERE g.invite_token=? AND g.archived=0
                """, (rs,n) -> info(rs, false), inviteToken).stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Ссылка устарела."));
        if (group.ownerUserId() == userId || groupForUser(userId).map(g -> g.id() == group.id()).orElse(false)) {
            throw new IllegalStateException("Ты уже в этой группе.");
        }
        jdbc.update("UPDATE group_request SET status='CANCELLED',decided_at=CURRENT_TIMESTAMP WHERE user_id=? AND status='PENDING'", userId);
        String displayName = jdbc.query("SELECT display_name FROM timetable_owner WHERE user_id=?",
                (rs, n) -> rs.getString(1), userId).stream().findFirst().orElse(null);
        String key = GroupDisplayNames.key(displayName, userId);
        boolean duplicate = pendingRequests(group.ownerUserId()).stream()
                .anyMatch(existing -> GroupDisplayNames.key(existing.displayName(), existing.userId()).equals(key));
        jdbc.update("INSERT INTO group_request(group_id,user_id,status) VALUES(?,?,'PENDING')", group.id(), userId);
        long requestId = jdbc.queryForObject("SELECT MAX(id) FROM group_request", Long.class);
        queue(group.ownerUserId(), "Заявка в группу «" + group.name() + "»: "
                        + GroupDisplayNames.label(displayName, userId, duplicate) + ".",
                "grp:a:" + requestId, "grp:r:" + requestId);
        return new JoinRequest(requestId, group.id(), group.name(), userId, "PENDING", displayName);
    }

    @Transactional
    public void approve(long ownerId, long requestId) {
        JoinRequest request = pendingOwned(ownerId, requestId);
        GroupInfo group = ownedActiveGroup(ownerId);
        if (hasActiveOwnedGroup(request.userId()))
            throw new IllegalStateException("Сначала передай или архивируй свою действующую группу.");
        jdbc.update("UPDATE group_member SET role='MEMBER' WHERE group_id=? AND user_id=?", group.id(), request.userId());
        jdbc.update("INSERT OR IGNORE INTO group_member(group_id,user_id,role) VALUES(?,?,'MEMBER')", group.id(), request.userId());
        // Leave the previous group only when the request is approved.
        jdbc.update("DELETE FROM group_member WHERE user_id=? AND group_id<>? AND group_id IN (SELECT id FROM group_space WHERE archived=0)", request.userId(), group.id());
        activateSchedule(request.userId(), group.scheduleId());
        jdbc.update("UPDATE group_request SET status='APPROVED',decided_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'", requestId);
        queue(request.userId(), "Заявка принята. Ты в группе «" + group.name() + "».", null, null);
    }

    @Transactional
    public void reject(long ownerId, long requestId) {
        JoinRequest request = pendingOwned(ownerId, requestId);
        jdbc.update("UPDATE group_request SET status='REJECTED',decided_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'", requestId);
        queue(request.userId(), "Заявка в группу «" + request.groupName() + "» отклонена.", null, null);
    }

    @Transactional
    public void setRole(long ownerId, long memberId, Role role) {
        GroupInfo group = ownedActiveGroup(ownerId);
        if (memberId == ownerId || role == Role.OWNER) throw new IllegalArgumentException("Используй передачу группы для смены старосты.");
        if (jdbc.update("UPDATE group_member SET role=? WHERE group_id=? AND user_id=?", role.name(), group.id(), memberId) != 1)
            throw new IllegalArgumentException("Участник не найден.");
    }

    @Transactional
    public void leave(long userId) {
        GroupInfo group = activeGroup(userId);
        if (group.ownerUserId() == userId) throw new IllegalStateException("Передай или архивируй группу перед выходом.");
        jdbc.update("DELETE FROM group_member WHERE group_id=? AND user_id=?", group.id(), userId);
        resetPersonal(userId);
    }

    @Transactional
    public void kick(long ownerId, long memberId) {
        GroupInfo group = ownedActiveGroup(ownerId);
        if (memberId == ownerId) throw new IllegalArgumentException("Нельзя исключить старосту.");
        if (jdbc.update("DELETE FROM group_member WHERE group_id=? AND user_id=?", group.id(), memberId) != 1)
            throw new IllegalArgumentException("Участник не найден.");
        resetPersonal(memberId);
        queue(memberId, "Ты исключён из группы «" + group.name() + "». Активно личное расписание.", null, null);
    }

    @Transactional
    public GroupInfo rotateInvite(long ownerId) {
        GroupInfo group = ownedActiveGroup(ownerId);
        jdbc.update("UPDATE group_space SET invite_token=? WHERE id=?", token(), group.id());
        return ownedActiveGroup(ownerId);
    }

    @Transactional
    public void transfer(long ownerId, long newOwnerId) {
        GroupInfo group = ownedActiveGroup(ownerId);
        if (newOwnerId == ownerId || hasActiveOwnedGroup(newOwnerId))
            throw new IllegalArgumentException("Выбери участника без своей действующей группы.");
        if (jdbc.update("UPDATE group_member SET role='OWNER' WHERE group_id=? AND user_id=?", group.id(), newOwnerId) != 1)
            throw new IllegalArgumentException("Участник не найден.");
        jdbc.update("UPDATE group_member SET role='MEMBER' WHERE group_id=? AND user_id=?", group.id(), ownerId);
        jdbc.update("UPDATE group_space SET owner_user_id=? WHERE id=?", newOwnerId, group.id());
        queue(newOwnerId, "Теперь ты староста группы «" + group.name() + "».", null, null);
        queue(ownerId, "Управление группой «" + group.name() + "» передано.", null, null);
    }

    @Transactional
    public void archive(long ownerId) {
        GroupInfo group = ownedActiveGroup(ownerId);
        List<Long> users = jdbc.query("SELECT user_id FROM group_member WHERE group_id=?",
                (rs,n) -> rs.getLong(1), group.id());
        jdbc.update("UPDATE group_space SET archived=1,invite_token=? WHERE id=?", token(), group.id());
        jdbc.update("UPDATE group_request SET status='CANCELLED',decided_at=CURRENT_TIMESTAMP WHERE group_id=? AND status='PENDING'", group.id());
        for (long user : users) {
            resetPersonal(user);
            if (user != ownerId) queue(user, "Группа «" + group.name() + "» архивирована. Активно личное расписание.", null, null);
        }
        jdbc.update("DELETE FROM group_member WHERE group_id=? AND user_id<>?", group.id(), ownerId);
    }

    @Transactional
    public GroupInfo restore(long ownerId) {
        GroupInfo group = archivedGroups(ownerId).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Архивной группы нет."));
        return restore(ownerId, group.id());
    }

    @Transactional
    public GroupInfo restore(long ownerId, long groupId) {
        if (hasActiveOwnedGroup(ownerId) || groupForUser(ownerId).isPresent())
            throw new IllegalStateException("Сначала выйди из текущей группы.");
        GroupInfo group = archivedGroups(ownerId).stream().filter(g -> g.id() == groupId).findFirst()
                .orElseThrow(() -> new IllegalStateException("Архивной группы нет."));
        jdbc.update("UPDATE group_space SET archived=0,invite_token=? WHERE id=?", token(), group.id());
        activateSchedule(ownerId, group.scheduleId());
        return groupForUser(ownerId).orElseThrow();
    }

    @Transactional
    public GroupInfo rename(long ownerId, String name) {
        GroupInfo group = ownedActiveGroup(ownerId);
        jdbc.update("UPDATE group_space SET name=? WHERE id=?", cleanName(name), group.id());
        return ownedActiveGroup(ownerId);
    }

    @Transactional
    public GroupInfo setGroupZone(long ownerId, ZoneId zone) {
        GroupInfo group = ownedActiveGroup(ownerId);
        jdbc.update("UPDATE schedule SET zone_id=? WHERE id=?", zone.getId(), group.scheduleId());
        return ownedActiveGroup(ownerId);
    }

    public ZoneId userZone(long userId) {
        return ZoneId.of(jdbc.queryForObject("SELECT zone_id FROM timetable_access WHERE user_id=?", String.class, userId));
    }

    public void setUserZone(long userId, ZoneId zone) {
        requireUser(userId);
        jdbc.update("UPDATE timetable_access SET zone_id=? WHERE user_id=?", zone.getId(), userId);
    }

    public void setChangeNotifications(long userId, boolean enabled) {
        GroupInfo group = activeGroup(userId);
        jdbc.update("UPDATE group_member SET change_notifications=? WHERE group_id=? AND user_id=?",
                enabled ? 1 : 0, group.id(), userId);
    }

    public void recordChange(long authorId, String text) {
        Optional<GroupInfo> group = groupForUser(authorId);
        if (group.isEmpty()) return;
        jdbc.update("""
                INSERT INTO group_notification_outbox(recipient_user_id,message)
                SELECT user_id,? FROM group_member
                WHERE group_id=? AND user_id<>? AND change_notifications=1
                """, text, group.get().id(), authorId);
    }

    private void queue(long userId, String message, String approve, String reject) {
        jdbc.update("INSERT INTO group_notification_outbox(recipient_user_id,message,callback_approve,callback_reject) VALUES(?,?,?,?)",
                userId, message, approve, reject);
    }

    private JoinRequest pendingOwned(long ownerId, long id) {
        return jdbc.query("""
                SELECT r.id,r.group_id,g.name,r.user_id,r.status,o.display_name FROM group_request r
                JOIN group_space g ON g.id=r.group_id
                LEFT JOIN timetable_owner o ON o.user_id=r.user_id
                WHERE r.id=? AND r.status='PENDING' AND g.owner_user_id=? AND g.archived=0
                """, (rs,n) -> request(rs), id, ownerId).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Заявка уже обработана или недоступна."));
    }

    private GroupInfo activeGroup(long userId) {
        return groupForUser(userId).orElseThrow(() -> new IllegalStateException("Ты не состоишь в группе."));
    }

    private GroupInfo ownedActiveGroup(long userId) {
        return ownedGroup(userId).filter(g -> !g.archived() && g.ownerUserId() == userId)
                .orElseThrow(() -> new IllegalStateException("Управлять группой может только староста."));
    }

    private boolean hasActiveOwnedGroup(long userId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM group_space WHERE owner_user_id=? AND archived=0", Integer.class, userId);
        return n != null && n > 0;
    }

    private void requireUser(long userId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM timetable_access WHERE user_id=?", Integer.class, userId);
        if (n == null || n == 0) throw new IllegalArgumentException("Сначала запусти бота через /start.");
    }

    private long personalSchedule(long userId) {
        return jdbc.queryForObject("SELECT personal_schedule_id FROM timetable_access WHERE user_id=?", Long.class, userId);
    }

    private void resetPersonal(long userId) {
        jdbc.update("UPDATE timetable_access SET active_schedule_id=personal_schedule_id WHERE user_id=?", userId);
        jdbc.update("DELETE FROM lesson_draft WHERE telegram_user_id=?", userId);
    }

    private void activateSchedule(long userId, long scheduleId) {
        jdbc.update("UPDATE timetable_access SET active_schedule_id=? WHERE user_id=?", scheduleId, userId);
        // A draft started on another schedule must not be completed on this one.
        jdbc.update("DELETE FROM lesson_draft WHERE telegram_user_id=?", userId);
    }

    private String cleanName(String value) {
        String result = value == null ? "" : value.strip();
        if (result.isBlank() || result.length() > 80) throw new IllegalArgumentException("Название группы: от 1 до 80 символов.");
        return result;
    }

    private String token() {
        byte[] bytes = new byte[16]; random.nextBytes(bytes); return HexFormat.of().formatHex(bytes);
    }

    private GroupInfo info(java.sql.ResultSet rs, boolean revealToken) throws java.sql.SQLException {
        return new GroupInfo(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4),
                ZoneId.of(rs.getString(5)), revealToken ? rs.getString(6) : null, rs.getInt(7) != 0);
    }

    private JoinRequest request(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new JoinRequest(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                rs.getString(5), rs.getString(6));
    }
}
