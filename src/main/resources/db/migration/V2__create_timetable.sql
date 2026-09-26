CREATE TABLE timetable_config (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    anchor_monday TEXT NOT NULL,
    anchor_week_type TEXT NOT NULL
        CHECK (anchor_week_type IN ('NUMERATOR', 'DENOMINATOR'))
);

CREATE TABLE lesson (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    day_of_week INTEGER NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    week_type TEXT NOT NULL
        CHECK (week_type IN ('EVERY', 'NUMERATOR', 'DENOMINATOR')),
    start_time TEXT NOT NULL,
    end_time TEXT NOT NULL,
    subject TEXT NOT NULL,
    room TEXT,
    CHECK (start_time < end_time)
);