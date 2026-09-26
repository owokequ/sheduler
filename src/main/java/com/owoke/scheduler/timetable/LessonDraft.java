package com.owoke.scheduler.timetable;

import java.time.DayOfWeek;

public record LessonDraft(DayOfWeek dayOfWeek, WeekType weekType) {
}
