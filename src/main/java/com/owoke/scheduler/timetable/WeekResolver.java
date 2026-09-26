package com.owoke.scheduler.timetable;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;

import org.springframework.stereotype.Component;

@Component
public class WeekResolver {
    /** Первая неделя семестра начинается в заданный понедельник и имеет номер 1. */
    public long semesterWeek(LocalDate date, LocalDate semesterMonday) {
        LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return ChronoUnit.WEEKS.between(semesterMonday, monday) + 1;
    }

    public WeekType resolve(LocalDate date, LocalDate semesterMonday) {
        // Номер недели, а не номер недели в календарном году, задаёт чётность.
        return semesterWeek(date, semesterMonday) % 2 == 0
                ? WeekType.EVEN : WeekType.ODD;
    }
}
