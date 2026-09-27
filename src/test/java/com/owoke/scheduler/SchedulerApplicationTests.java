package com.owoke.scheduler;

import static org.junit.jupiter.api.Assertions.*;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.owoke.scheduler.commute.CommuteRepository;
import com.owoke.scheduler.commute.CommuteService;
import com.owoke.scheduler.timetable.TimetableService;
import com.owoke.scheduler.timetable.WeekMode;
import com.owoke.scheduler.timetable.WeekType;

@SpringBootTest(properties = {
        "scheduler.telegram.token=test-token",
        "spring.datasource.url=jdbc:sqlite::memory:",
        "scheduler.telegram.polling-enabled=false",
        "scheduler.reminders.enabled=false"
})
class SchedulerApplicationTests {
    @Autowired TimetableService timetable;
    @Autowired CommuteService commute;
    @Autowired CommuteRepository trips;

    @Test
    @Transactional
    void scheduleIsIsolatedAndRespectsSemesterBoundaries() {
        LocalDate monday = LocalDate.of(2026, 8, 31);
        timetable.registerIfNeeded(101, "One", monday);
        timetable.registerIfNeeded(102, "Two", monday);
        timetable.beginLessonEntry(101, DayOfWeek.MONDAY, WeekType.ODD);
        timetable.completeLessonEntry(101, "09:00 10:30 Mathematics | 305");
        var lesson = timetable.lessonsForDate(101, monday).getFirst();
        assertTrue(timetable.lessonsForDate(102, monday).isEmpty());
        assertFalse(timetable.deleteLesson(102, lesson.id()));
        assertTrue(timetable.findLesson(102, lesson.id()).isEmpty());
        assertTrue(timetable.lessonsForDate(101, monday.minusWeeks(1)).isEmpty());
        assertTrue(timetable.lessonsForDate(101, monday.plusWeeks(1)).isEmpty());
        assertEquals(1, timetable.lessonsForDate(101, monday.plusWeeks(16)).size());
        assertTrue(timetable.lessonsForDate(101, monday.plusWeeks(18)).isEmpty());
        timetable.setWeekMode(101, WeekMode.COMMON);
        assertFalse(timetable.isCommonSchedule(101));
    }

    @Test
    @Transactional
    void commonScheduleWorksOutsideSemesterAndInvalidInputKeepsDraft() {
        LocalDate monday = LocalDate.of(2026, 8, 31);
        timetable.registerIfNeeded(103, "Common", monday);
        timetable.setWeekMode(103, WeekMode.COMMON);
        timetable.beginLessonEntry(103, DayOfWeek.MONDAY, WeekType.ODD);
        timetable.completeLessonEntry(103, "10:00 09:00 Invalid");
        assertTrue(timetable.hasPendingLesson(103));
        timetable.completeLessonEntry(103, "09:00 10:30 Valid");
        assertFalse(timetable.hasPendingLesson(103));
        assertEquals(WeekType.EVERY, timetable.lessonsForDate(103, monday.plusWeeks(30)).getFirst().weekType());
    }

    @Test
    @Transactional
    void travelEstimateFiltersOutliersAndKeepsUsersSeparate() {
        timetable.registerIfNeeded(104, "Trips", LocalDate.of(2026, 8, 31));
        assertEquals(60, commute.estimate(104, 60).orElseThrow().minutes());
        for (long seconds : new long[] {299, 300, 600, 900, 1200, 14400, 14401}) {
            trips.start(104, Instant.EPOCH);
            long tripId = trips.active(104).orElseThrow().id();
            trips.finish(104, tripId, Instant.EPOCH.plusSeconds(seconds), seconds);
        }
        var estimate = commute.estimate(104, 60).orElseThrow();
        assertEquals(5, estimate.tripCount());
        assertEquals(20, estimate.minutes());
        assertTrue(estimate.measured());
        assertTrue(commute.estimate(105, null).isEmpty());
    }

	@Test
	void contextLoads() {
	}

}
