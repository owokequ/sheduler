
CREATE TABLE bot_state (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    next_update_offset INTEGER NOT NULL
);

INSERT INTO bot_state (id, next_update_offset) VALUES (1, 0);