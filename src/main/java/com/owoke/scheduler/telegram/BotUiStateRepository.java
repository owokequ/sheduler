package com.owoke.scheduler.telegram;

import java.util.Optional;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BotUiStateRepository {
    private final JdbcTemplate jdbc;

    public BotUiStateRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public BotUiState find(long userId) {
        Optional<BotUiState> state = jdbc.query("""
                SELECT screen, selected_day, pending_delete_id, screen_message_id, inline_ui
                FROM bot_ui_state WHERE telegram_user_id = ?
                """, (rs, rowNum) -> new BotUiState(
                        BotScreen.valueOf(rs.getString("screen")),
                        nullableInt(rs, "selected_day"),
                        nullableLong(rs, "pending_delete_id"),
                        nullableLong(rs, "screen_message_id"),
                        rs.getBoolean("inline_ui")), userId)
                .stream().findFirst();
        return state.orElseGet(BotUiState::initial);
    }

    public void save(long userId, BotUiState state) {
        jdbc.update("""
                INSERT INTO bot_ui_state (telegram_user_id, screen, selected_day,
                                          pending_delete_id, screen_message_id, inline_ui)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(telegram_user_id) DO UPDATE SET
                    screen = excluded.screen,
                    selected_day = excluded.selected_day,
                    pending_delete_id = excluded.pending_delete_id,
                    screen_message_id = excluded.screen_message_id,
                    inline_ui = excluded.inline_ui
                """, userId, state.screen().name(), state.selectedDay(),
                state.pendingDeleteId(), state.screenMessageId(), state.inlineUi());
    }

    private Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
