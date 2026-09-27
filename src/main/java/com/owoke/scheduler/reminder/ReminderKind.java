package com.owoke.scheduler.reminder;

/** Разные события одного календарного дня требуют независимой дедупликации. */
public enum ReminderKind {
    CLASS,
    FREE
}
