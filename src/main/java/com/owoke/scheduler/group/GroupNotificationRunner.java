package com.owoke.scheduler.group;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.owoke.scheduler.telegram.TelegramApiClient;
import com.owoke.scheduler.telegram.TelegramApiException;

/** A failed DM never rolls back a schedule change or blocks the following recipient. */
@Component
public class GroupNotificationRunner {
    private final JdbcTemplate jdbc;
    private final TelegramApiClient telegram;

    public GroupNotificationRunner(JdbcTemplate jdbc, TelegramApiClient telegram) {
        this.jdbc = jdbc;
        this.telegram = telegram;
    }

    @Scheduled(initialDelay = 20_000, fixedDelay = 30_000)
    public void deliver() {
        List<Notice> due = jdbc.query("""
                SELECT id,recipient_user_id,message,callback_approve,callback_reject,attempts
                FROM group_notification_outbox
                WHERE delivered_at IS NULL AND terminal=0 AND next_attempt_at<=CURRENT_TIMESTAMP
                ORDER BY id LIMIT 50
                """, (rs,n) -> new Notice(rs.getLong(1), rs.getLong(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getInt(6)));
        for (Notice notice : due) {
            try {
                Map<String, Object> markup = notice.approve() == null ? null : Map.of(
                        "inline_keyboard", List.of(List.of(
                                Map.of("text", "Принять", "callback_data", notice.approve()),
                                Map.of("text", "Отклонить", "callback_data", notice.reject()))));
                telegram.sendMessage(notice.userId(), notice.message(), markup);
                jdbc.update("UPDATE group_notification_outbox SET delivered_at=CURRENT_TIMESTAMP WHERE id=?", notice.id());
            } catch (TelegramApiException e) {
                if (e.errorCode() == 403 || (e.errorCode() >= 400 && e.errorCode() < 500 && e.errorCode() != 429)) {
                    jdbc.update("UPDATE group_notification_outbox SET terminal=1,attempts=attempts+1 WHERE id=?", notice.id());
                } else retry(notice);
            } catch (Exception e) {
                retry(notice);
            }
        }
    }

    private void retry(Notice notice) {
        // Network failures, Telegram 429 and 5xx may clear later. Keep the event durable.
        int delay = Math.min(3600, 30 << Math.min(notice.attempts(), 6));
        jdbc.update("""
                UPDATE group_notification_outbox SET attempts=attempts+1,
                next_attempt_at=datetime('now', '+' || ? || ' seconds') WHERE id=?
                """, delay, notice.id());
    }

    private record Notice(long id, long userId, String message, String approve, String reject, int attempts) { }
}
