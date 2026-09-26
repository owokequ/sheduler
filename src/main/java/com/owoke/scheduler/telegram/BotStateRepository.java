package com.owoke.scheduler.telegram;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BotStateRepository {
    private final JdbcTemplate jdbc;

    public BotStateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Позиция long polling хранится в SQLite, чтобы не терять её после рестарта. */
    public long readOffset() {
        Long offset = jdbc.queryForObject(
                "SELECT next_update_offset FROM bot_state WHERE id = 1",
                Long.class);
        if (offset == null) {
            throw new IllegalStateException("В bot_state нет offset");
        }
        return offset;
    }

    public void saveOffset(long offset) {
        int changed = jdbc.update(
                "UPDATE bot_state SET next_update_offset = ? WHERE id = 1",
                offset);
        if (changed != 1) {
            throw new IllegalStateException("Не удалось сохранить offset");
        }
    }
}
