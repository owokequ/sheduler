package com.owoke.scheduler.timetable;

import java.time.DayOfWeek;
import java.time.LocalTime;

/**
 * Одна пара в расписании. Недели и чётность хранятся отдельно, чтобы
 * поддерживать как диапазон учебных недель, так и режим «чётная/нечётная».
 */
public record Lesson(
        long id,
        DayOfWeek dayOfWeek,
        WeekType weekType,
        LocalTime startTime,
        LocalTime endTime,
        String subject,
        String room,
        int firstWeek,
        int lastWeek,
        WeekParity parity
) {
}
