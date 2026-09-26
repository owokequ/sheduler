package com.owoke.scheduler.reminder;

import java.time.LocalDate;

/** Персональные настройки напоминания и дата последней отправки. */
public record ReminderSettings(long userId, boolean enabled, int leadMinutes,
        int bufferMinutes, Integer estimateMinutes, LocalDate lastSentDate) {
}
