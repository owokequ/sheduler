package com.owoke.scheduler.reminder;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final Clock clock;

    @Autowired
    public MorningReminderRunner(ReminderSettingsRepository settings,
            MorningReminderService reminders, TelegramApiClient telegram) {
        this(settings, reminders, telegram, Clock.system(MorningReminderService.MOSCOW));
    }

    MorningReminderRunner(ReminderSettingsRepository settings,
            MorningReminderService reminders, TelegramApiClient telegram, Clock clock) {
        this.settings = settings;
        this.reminders = reminders;
        this.telegram = telegram;
        this.clock = clock;
    }

    @Scheduled(initialDelay = 10_000, fixedDelay = 60_000)
    public void sendDueReminders() {
        // Журнал по дате расписания не даёт отправить напоминание дважды после рестарта.
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        for (ReminderSettings choice : settings.enabled()) {
            try {
                // Отправка для завтрашней пары может быть сегодня, для вчерашней — после полуночи.
                for (LocalDate scheduleDate = today.minusDays(1);
                        !scheduleDate.isAfter(today.plusDays(1));
                        scheduleDate = scheduleDate.plusDays(1)) {
                    if (settings.wasSent(choice.userId(), scheduleDate)) {
                        continue;
                    }
                    LocalDateTime due = reminders.sendDateTime(choice.userId(), scheduleDate)
                            .orElse(null);
                    // Если сервер долго был выключен, старое сообщение уже бесполезно.
                    if (due == null || now.isBefore(due) || now.isAfter(due.plusHours(2))) {
                        continue;
                    }
                    telegram.sendMessage(choice.userId(), reminders.today(choice.userId(), scheduleDate),
                            TelegramKeyboards.morningTrip(today));
                    settings.markSent(choice.userId(), scheduleDate);
                }
            } catch (Exception e) {
                log.error("Не удалось отправить утреннее сообщение пользователю {}",
                        choice.userId(), e);
            }
        }
    }
}
