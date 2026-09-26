CREATE TABLE lesson_new (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    day_of_week INTEGER NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    week_type TEXT NOT NULL
        CHECK (week_type IN ('EVERY', 'NUMERATOR', 'DENOMINATOR')),
    start_time TEXT NOT NULL,
    end_time TEXT NOT NULL,
    subject TEXT NOT NULL,
    room TEXT,
    owner_user_id INTEGER NOT NULL REFERENCES timetable_owner(user_id),
    first_week INTEGER NOT NULL DEFAULT 1 CHECK (first_week BETWEEN 1 AND 18),
    last_week INTEGER NOT NULL DEFAULT 18 CHECK (last_week BETWEEN 1 AND 18),
    parity TEXT NOT NULL DEFAULT 'EVERY'
        CHECK (parity IN ('EVERY', 'ODD', 'EVEN')),
    CHECK (start_time < end_time),
    CHECK (first_week <= last_week)
);

INSERT INTO lesson_new (id, day_of_week, week_type, start_time, end_time,
                        subject, room, owner_user_id, first_week, last_week, parity)
SELECT id, day_of_week, week_type, start_time, end_time,
       subject, room, owner_user_id, first_week, last_week, parity
FROM lesson;

DROP TABLE lesson;
ALTER TABLE lesson_new RENAME TO lesson;
CREATE INDEX lesson_owner_day ON lesson(owner_user_id, day_of_week, start_time);
