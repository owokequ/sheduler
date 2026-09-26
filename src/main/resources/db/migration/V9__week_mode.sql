ALTER TABLE timetable_owner ADD COLUMN week_mode TEXT NOT NULL DEFAULT 'ODD_EVEN'
    CHECK (week_mode IN ('ODD_EVEN', 'COMMON'));
