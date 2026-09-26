CREATE TABLE timetable_settings (
    owner_user_id INTEGER PRIMARY KEY REFERENCES timetable_owner(user_id),
    anchor_monday TEXT NOT NULL,
    anchor_week_type TEXT NOT NULL
        CHECK (anchor_week_type IN ('NUMERATOR', 'DENOMINATOR'))
);

INSERT INTO timetable_settings (owner_user_id, anchor_monday, anchor_week_type)
SELECT 5431058240, anchor_monday, anchor_week_type
FROM timetable_config
WHERE id = 1;
