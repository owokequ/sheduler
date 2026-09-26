CREATE TABLE lesson_draft (
    telegram_user_id INTEGER PRIMARY KEY,
    day_of_week INTEGER NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    week_type TEXT NOT NULL
        CHECK (week_type IN ('EVERY', 'NUMERATOR', 'DENOMINATOR'))
);
