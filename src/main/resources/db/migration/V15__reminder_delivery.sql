CREATE TABLE reminder_delivery (
    user_id INTEGER NOT NULL REFERENCES reminder_settings(user_id),
    schedule_date TEXT NOT NULL,
    PRIMARY KEY (user_id, schedule_date)
);

INSERT INTO reminder_delivery (user_id, schedule_date)
SELECT user_id, last_sent_date FROM reminder_settings
WHERE last_sent_date IS NOT NULL;
