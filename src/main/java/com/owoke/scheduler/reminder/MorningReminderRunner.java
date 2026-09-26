package com.owoke.scheduler.reminder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.owoke.scheduler.telegram.TelegramApiClient;
import com.owoke.scheduler.telegram.TelegramKeyboards;

@Component
@ConditionalOnProperty(prefix = "scheduler.reminders", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class MorningReminderRunner {
    private static final Logger log = LoggerFactory.getLogger(MorningReminderRunner.class);

    private final ReminderSettingsRepository settings;
    private final MorningReminderService reminders;
    private final TelegramApiClient telegram;

    public MorningReminderRunner(ReminderSettingsRepository settings,
            MorningReminderService reminders, TelegramApiClient telegram) {
        this.settings = settings;
        this.reminders = reminders;
        this.telegram = telegram;
    }

    @Scheduled(initialDelay = 10_000, fixedDelay = 60_000)
    public void sendDueReminders() {
        // last_sent_date не даёт отправить одно напоминание дважды после рестарта.
        LocalDateTime now = LocalDateTime.now(MorningReminderService.MOSCOW);
        LocalDate today = now.toLocalDate();
        for (ReminderSettings choice : settings.enabled()) {
            try {
                if (today.equals(choice.lastSentDate())) {
                    continue;
                }
                LocalTime sendTime = reminders.sendTime(choice.userId(), today).orElse(null);
                if (sendTime == null) {
                    continue;
                }
                LocalDateTime due = today.atTime(sendTime);
                // Если сервер долго был выключен, старое утреннее сообщение уже бесполезно.
                if (now.isBefore(due) || now.isAfter(due.plusHours(2))) {
                    continue;
                }
                telegram.sendMessage(choice.userId(), reminders.today(choice.userId(), today),
                        TelegramKeyboards.morningTrip(today));
                settings.markSent(choice.userId(), today);
            } catch (Exception e) {
                log.error("Не удалось отправить утреннее сообщение пользователю {}",
                        choice.userId(), e);
            }
        }
    }
}
