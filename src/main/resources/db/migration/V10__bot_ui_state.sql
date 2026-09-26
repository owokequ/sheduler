CREATE TABLE bot_ui_state (
    telegram_user_id INTEGER PRIMARY KEY,
    screen TEXT NOT NULL,
    selected_day INTEGER CHECK (selected_day BETWEEN 1 AND 7),
    pending_delete_id INTEGER,
    screen_message_id INTEGER,
    sticker_message_id INTEGER
);
