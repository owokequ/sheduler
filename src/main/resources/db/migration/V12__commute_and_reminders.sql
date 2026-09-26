CREATE TABLE commute_trip (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL REFERENCES timetable_access(user_id),
    departed_at TEXT NOT NULL,
    trolley_at TEXT,
    metro_at TEXT,
    arrived_at TEXT,
    duration_seconds INTEGER
);

CREATE INDEX commute_trip_user_recent ON commute_trip(user_id, id DESC);

CREATE TABLE reminder_settings (
    user_id INTEGER PRIMARY KEY REFERENCES timetable_access(user_id),
    enabled INTEGER NOT NULL DEFAULT 0,
    send_time TEXT NOT NULL DEFAULT '06:30',
    buffer_minutes INTEGER NOT NULL DEFAULT 5,
    estimate_minutes INTEGER,
    last_sent_date TEXT
);
