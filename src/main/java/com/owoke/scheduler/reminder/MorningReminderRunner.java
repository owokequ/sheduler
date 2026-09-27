package com.owoke.scheduler.reminder;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;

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
        Instant now = clock.instant();
        for (ReminderSettings choice : settings.enabled()) {
            try {
                long userId = choice.userId();
                long scheduleId = reminders.activeScheduleId(userId);
                ZoneId scheduleZone = reminders.scheduleZone(userId);
                LocalDate today = LocalDate.ofInstant(now, scheduleZone);
                LocalDate userToday = LocalDate.ofInstant(now, reminders.userZone(userId));
                // Даже при максимальной разнице поясов и интервале 24 часа нужная дата
                // расписания находится в трёх днях от текущей даты группы.
                for (LocalDate scheduleDate = today.minusDays(3);
                        !scheduleDate.isAfter(today.plusDays(3));
                        scheduleDate = scheduleDate.plusDays(1)) {
                    if (settings.wasSent(userId, scheduleId, scheduleDate,
                            ReminderKind.CLASS)) {
                        continue;
                    }
                    Instant due = reminders.sendClassInstant(userId, scheduleDate)
                            .orElse(null);
                    // Если сервер долго был выключен, старое сообщение уже бесполезно.
                    if (due == null || now.isBefore(due)
                            || now.isAfter(due.plusSeconds(7200))) {
                        continue;
                    }
                    // Одобрение заявки могло сменить активное расписание за время обхода.
                    if (reminders.activeScheduleId(userId) != scheduleId) {
                        break;
                    }
                    telegram.sendMessage(userId, reminders.today(userId, scheduleDate),
                            TelegramKeyboards.morningTrip(userToday));
                    settings.markSent(userId, scheduleId, scheduleDate,
                            ReminderKind.CLASS);
                }
                for (LocalDate localDate = userToday.minusDays(1);
                        !localDate.isAfter(userToday.plusDays(1));
                        localDate = localDate.plusDays(1)) {
                    if (settings.wasSent(userId, scheduleId, localDate,
                            ReminderKind.FREE)) {
                        continue;
                    }
                    Instant due = reminders.sendFreeDayInstant(userId, localDate)
                            .orElse(null);
                    if (due == null || now.isBefore(due)
                            || now.isAfter(due.plusSeconds(7200))) {
                        continue;
                    }
                    if (reminders.activeScheduleId(userId) != scheduleId) {
                        break;
                    }
                    telegram.sendMessage(userId, reminders.freeDay(userId, localDate),
                            TelegramKeyboards.morningTrip(userToday));
                    settings.markSent(userId, scheduleId, localDate,
                            ReminderKind.FREE);
                }
            } catch (Exception e) {
                log.error("Не удалось отправить утреннее сообщение пользователю {}",
                        choice.userId(), e);
            }
        }
    }
}
