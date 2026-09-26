ALTER TABLE reminder_settings ADD COLUMN lead_minutes INTEGER NOT NULL DEFAULT 120;

CREATE TABLE reminder_day_time (
    user_id INTEGER NOT NULL REFERENCES timetable_access(user_id),
    day_of_week INTEGER NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    send_time TEXT NOT NULL,
    PRIMARY KEY (user_id, day_of_week)
);

INSERT INTO reminder_settings (user_id, enabled, buffer_minutes, estimate_minutes)
SELECT 5431058240, 1, 5, 55
WHERE EXISTS (SELECT 1 FROM timetable_access WHERE user_id = 5431058240)
ON CONFLICT(user_id) DO UPDATE SET
    enabled = 1, buffer_minutes = 5, estimate_minutes = 55;
