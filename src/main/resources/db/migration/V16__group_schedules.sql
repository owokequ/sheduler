-- Keep timetable_access rows: commute and reminder data refer to their user IDs.
CREATE TABLE schedule (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    legacy_owner_user_id INTEGER UNIQUE REFERENCES timetable_owner(user_id),
    semester_monday TEXT NOT NULL,
    week_mode TEXT NOT NULL CHECK (week_mode IN ('COMMON', 'ODD_EVEN')),
    zone_id TEXT NOT NULL DEFAULT 'Europe/Moscow'
);

INSERT INTO schedule (legacy_owner_user_id, semester_monday, week_mode)
SELECT user_id, semester_monday, week_mode FROM timetable_owner;

ALTER TABLE timetable_access ADD COLUMN personal_schedule_id INTEGER REFERENCES schedule(id);
ALTER TABLE timetable_access ADD COLUMN active_schedule_id INTEGER REFERENCES schedule(id);
ALTER TABLE timetable_access ADD COLUMN zone_id TEXT NOT NULL DEFAULT 'Europe/Moscow';

UPDATE timetable_access
SET personal_schedule_id = (SELECT id FROM schedule WHERE legacy_owner_user_id = timetable_access.user_id),
    active_schedule_id = (SELECT id FROM schedule WHERE legacy_owner_user_id = timetable_access.owner_user_id);

-- Legacy viewers already share a schedule. Give each viewer an empty personal copy.
INSERT INTO schedule (semester_monday, week_mode)
SELECT o.semester_monday, o.week_mode
FROM timetable_access a JOIN timetable_owner o ON o.user_id = a.owner_user_id
WHERE a.personal_schedule_id IS NULL ORDER BY a.user_id;

UPDATE timetable_access
SET personal_schedule_id = (
    SELECT MAX(id) FROM schedule WHERE legacy_owner_user_id IS NOT NULL
)
    + (
    SELECT COUNT(*) FROM timetable_access a2
    WHERE a2.user_id NOT IN (SELECT user_id FROM timetable_owner)
      AND a2.user_id <= timetable_access.user_id
)
WHERE personal_schedule_id IS NULL;

CREATE TABLE lesson_new (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    schedule_id INTEGER NOT NULL REFERENCES schedule(id),
    day_of_week INTEGER NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    week_type TEXT NOT NULL CHECK (week_type IN ('EVERY', 'ODD', 'EVEN')),
    start_time TEXT NOT NULL,
    end_time TEXT NOT NULL,
    subject TEXT NOT NULL,
    room TEXT,
    first_week INTEGER NOT NULL DEFAULT 1 CHECK (first_week BETWEEN 1 AND 18),
    last_week INTEGER NOT NULL DEFAULT 18 CHECK (last_week BETWEEN 1 AND 18),
    parity TEXT NOT NULL DEFAULT 'EVERY' CHECK (parity IN ('EVERY', 'ODD', 'EVEN')),
    CHECK (start_time < end_time),
    CHECK (first_week <= last_week)
);

INSERT INTO lesson_new (id, schedule_id, day_of_week, week_type, start_time, end_time,
                        subject, room, first_week, last_week, parity)
SELECT l.id, s.id, l.day_of_week, l.week_type, l.start_time, l.end_time,
       l.subject, l.room, l.first_week, l.last_week, l.parity
FROM lesson l JOIN schedule s ON s.legacy_owner_user_id = l.owner_user_id;
DROP TABLE lesson;
ALTER TABLE lesson_new RENAME TO lesson;
CREATE INDEX lesson_schedule_day ON lesson(schedule_id, day_of_week, start_time);

CREATE TABLE group_space (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    schedule_id INTEGER NOT NULL UNIQUE REFERENCES schedule(id),
    owner_user_id INTEGER NOT NULL REFERENCES timetable_access(user_id),
    name TEXT NOT NULL,
    invite_token TEXT NOT NULL UNIQUE,
    archived INTEGER NOT NULL DEFAULT 0 CHECK (archived IN (0, 1))
);
CREATE UNIQUE INDEX one_active_group_per_owner ON group_space(owner_user_id) WHERE archived = 0;

CREATE TABLE group_member (
    group_id INTEGER NOT NULL REFERENCES group_space(id),
    user_id INTEGER NOT NULL REFERENCES timetable_access(user_id),
    role TEXT NOT NULL CHECK (role IN ('OWNER', 'EDITOR', 'MEMBER')),
    change_notifications INTEGER NOT NULL DEFAULT 1 CHECK (change_notifications IN (0, 1)),
    PRIMARY KEY (group_id, user_id)
);
CREATE INDEX group_member_user ON group_member(user_id);

-- A legacy owner with other users becomes a group; copy its original timetable
-- into a separate personal schedule before the group can be edited.
INSERT INTO group_space (schedule_id, owner_user_id, name, invite_token)
SELECT s.id, o.user_id, o.display_name || ' — группа', lower(hex(randomblob(16)))
FROM timetable_owner o JOIN schedule s ON s.legacy_owner_user_id = o.user_id
WHERE EXISTS (SELECT 1 FROM timetable_access a
              WHERE a.owner_user_id = o.user_id AND a.user_id <> o.user_id);

INSERT INTO schedule (semester_monday, week_mode)
SELECT s.semester_monday, s.week_mode
FROM group_space g JOIN schedule s ON s.id = g.schedule_id ORDER BY g.owner_user_id;

-- The preceding ordinal is over all legacy group owners. Its schedule rows were
-- appended after viewer personal schedules, so use exact row-number pairing.
UPDATE timetable_access
SET personal_schedule_id = (
    SELECT s.id FROM schedule s WHERE s.id =
      (SELECT MAX(id) FROM schedule) - (SELECT COUNT(*) FROM group_space) +
      (SELECT COUNT(*) FROM group_space g WHERE g.owner_user_id <= timetable_access.user_id)
)
WHERE user_id IN (SELECT owner_user_id FROM group_space);

INSERT INTO lesson (schedule_id, day_of_week, week_type, start_time, end_time,
                    subject, room, first_week, last_week, parity)
SELECT a.personal_schedule_id, l.day_of_week, l.week_type, l.start_time, l.end_time,
       l.subject, l.room, l.first_week, l.last_week, l.parity
FROM group_space g JOIN timetable_access a ON a.user_id = g.owner_user_id
JOIN lesson l ON l.schedule_id = g.schedule_id;

INSERT INTO group_member (group_id, user_id, role)
SELECT g.id, a.user_id, CASE WHEN a.user_id = g.owner_user_id THEN 'OWNER' ELSE 'MEMBER' END
FROM group_space g JOIN timetable_access a ON a.active_schedule_id = g.schedule_id;

CREATE TABLE group_request (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    group_id INTEGER NOT NULL REFERENCES group_space(id),
    user_id INTEGER NOT NULL REFERENCES timetable_access(user_id),
    status TEXT NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TEXT
);
CREATE UNIQUE INDEX one_pending_request_per_user ON group_request(user_id) WHERE status = 'PENDING';
CREATE INDEX group_request_pending ON group_request(group_id, status, id);

CREATE TABLE group_notification_outbox (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    recipient_user_id INTEGER NOT NULL REFERENCES timetable_access(user_id),
    message TEXT NOT NULL,
    callback_approve TEXT,
    callback_reject TEXT,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    delivered_at TEXT,
    terminal INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX group_notification_due ON group_notification_outbox(delivered_at, terminal, next_attempt_at);

CREATE TABLE reminder_delivery_new (
    user_id INTEGER NOT NULL REFERENCES reminder_settings(user_id),
    schedule_id INTEGER NOT NULL REFERENCES schedule(id),
    schedule_date TEXT NOT NULL,
    kind TEXT NOT NULL DEFAULT 'CLASS' CHECK (kind IN ('CLASS', 'FREE')),
    PRIMARY KEY (user_id, schedule_id, schedule_date, kind)
);
INSERT INTO reminder_delivery_new (user_id, schedule_id, schedule_date)
SELECT d.user_id, a.active_schedule_id, d.schedule_date
FROM reminder_delivery d JOIN timetable_access a ON a.user_id = d.user_id;
DROP TABLE reminder_delivery;
ALTER TABLE reminder_delivery_new RENAME TO reminder_delivery;
