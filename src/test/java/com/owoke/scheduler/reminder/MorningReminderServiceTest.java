package com.owoke.scheduler.reminder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.owoke.scheduler.commute.CommuteService;
import com.owoke.scheduler.timetable.Lesson;
import com.owoke.scheduler.timetable.TimetableService;

class MorningReminderServiceTest {
    private final ReminderSettingsRepository settings = mock(ReminderSettingsRepository.class);
    private final TimetableService timetable = mock(TimetableService.class);
    private final MorningReminderService service = new MorningReminderService(settings,
            mock(CommuteService.class), timetable);
    private final LocalDate monday = LocalDate.of(2026, 9, 28);

    private void moscow() {
        when(timetable.scheduleZone(7)).thenReturn(ZoneId.of("Europe/Moscow"));
        when(timetable.userZone(7)).thenReturn(ZoneId.of("Europe/Moscow"));
    }

    @Test
    void relativeTimeRetainsPreviousDateAndLegacyTime() {
        moscow();
        when(settings.dayTime(7, DayOfWeek.MONDAY)).thenReturn(Optional.empty());
        Lesson lesson = mock(Lesson.class);
        when(lesson.startTime()).thenReturn(LocalTime.of(1, 0));
        when(timetable.lessonsForDate(7, monday)).thenReturn(List.of(lesson));
        when(settings.get(7)).thenReturn(new ReminderSettings(7, true, 120, 15, null, null));

        assertEquals(Optional.of(LocalDateTime.of(2026, 9, 27, 23, 0)),
                service.sendDateTime(7, monday));
        assertEquals(Optional.of(LocalTime.of(23, 0)), service.sendTime(7, monday));
    }

    @Test
    void dayOverrideOnFreeDayStillSends() {
        moscow();
        when(settings.dayTime(7, DayOfWeek.MONDAY)).thenReturn(Optional.of(LocalTime.of(0, 30)));

        assertEquals(Optional.of(monday.atTime(0, 30)), service.sendDateTime(7, monday));
    }

    @Test
    void exactOverrideUsesLocalClassDayEvenWhenItFollowsGroupDay() {
        when(timetable.scheduleZone(7)).thenReturn(ZoneId.of("America/Los_Angeles"));
        when(timetable.userZone(7)).thenReturn(ZoneId.of("Pacific/Auckland"));
        Lesson lesson = mock(Lesson.class);
        when(lesson.startTime()).thenReturn(LocalTime.of(23, 30));
        when(timetable.lessonsForDate(7, monday)).thenReturn(List.of(lesson));
        when(settings.dayTime(7, DayOfWeek.TUESDAY)).thenReturn(Optional.of(LocalTime.of(6, 0)));

        assertEquals(Optional.of(monday.plusDays(1).atTime(6, 0)
                        .atZone(ZoneId.of("Pacific/Auckland")).toInstant()),
                service.sendInstant(7, monday));
        verify(settings).dayTime(7, DayOfWeek.TUESDAY);
    }

    @Test
    void gapMovesForwardAndOverlapUsesEarlierOffset() {
        ZoneId berlin = ZoneId.of("Europe/Berlin");
        when(timetable.scheduleZone(7)).thenReturn(berlin);
        when(timetable.userZone(7)).thenReturn(berlin);
        Lesson lesson = mock(Lesson.class);
        when(lesson.startTime()).thenReturn(LocalTime.NOON);
        LocalDate gap = LocalDate.of(2026, 3, 29);
        LocalDate overlap = LocalDate.of(2026, 10, 25);
        when(timetable.lessonsForDate(7, gap)).thenReturn(List.of(lesson));
        when(timetable.lessonsForDate(7, overlap)).thenReturn(List.of(lesson));
        when(settings.dayTime(7, DayOfWeek.SUNDAY)).thenReturn(Optional.of(LocalTime.of(2, 30)));

        assertEquals(Optional.of(Instant.parse("2026-03-29T01:00:00Z")),
                service.sendInstant(7, gap));
        assertEquals(Optional.of(Instant.parse("2026-10-25T00:30:00Z")),
                service.sendInstant(7, overlap));
    }

    @Test
    void classStartInGapMovesToFirstValidMinute() {
        ZoneId berlin = ZoneId.of("Europe/Berlin");
        when(timetable.scheduleZone(7)).thenReturn(berlin);
        when(timetable.userZone(7)).thenReturn(berlin);
        LocalDate gap = LocalDate.of(2026, 3, 29);
        Lesson lesson = mock(Lesson.class);
        when(lesson.startTime()).thenReturn(LocalTime.of(2, 30));
        when(timetable.lessonsForDate(7, gap)).thenReturn(List.of(lesson));
        when(settings.dayTime(7, DayOfWeek.SUNDAY)).thenReturn(Optional.empty());
        when(settings.get(7)).thenReturn(new ReminderSettings(7, true, 0, 5, null, null));

        assertEquals(Optional.of(Instant.parse("2026-03-29T01:00:00Z")),
                service.sendClassInstant(7, gap));
    }

    @Test
    void exactOverrideCanBeAfterClassStarts() {
        moscow();
        Lesson lesson = mock(Lesson.class);
        when(lesson.startTime()).thenReturn(LocalTime.of(8, 0));
        when(timetable.lessonsForDate(7, monday)).thenReturn(List.of(lesson));
        when(settings.dayTime(7, DayOfWeek.MONDAY)).thenReturn(Optional.of(LocalTime.of(9, 0)));

        assertEquals(Optional.of(monday.atTime(9, 0).atZone(ZoneId.of("Europe/Moscow"))
                .toInstant()), service.sendInstant(7, monday));
    }

    @Test
    void freeLocalMondayAndTuesdayClassFromGroupMondayAreIndependent() {
        when(timetable.scheduleZone(7)).thenReturn(ZoneId.of("America/Los_Angeles"));
        when(timetable.userZone(7)).thenReturn(ZoneId.of("Pacific/Auckland"));
        Lesson lesson = mock(Lesson.class);
        when(lesson.startTime()).thenReturn(LocalTime.of(23, 30));
        when(timetable.lessonsForDate(7, monday)).thenReturn(List.of(lesson));
        when(settings.dayTime(7, DayOfWeek.MONDAY)).thenReturn(Optional.of(LocalTime.of(8, 0)));
        when(settings.dayTime(7, DayOfWeek.TUESDAY)).thenReturn(Optional.of(LocalTime.of(7, 0)));

        assertEquals(Optional.of(monday.atTime(8, 0)
                        .atZone(ZoneId.of("Pacific/Auckland")).toInstant()),
                service.sendFreeDayInstant(7, monday));
        assertEquals(Optional.empty(), service.sendFreeDayInstant(7, monday.plusDays(1)));
        assertEquals(Optional.of(monday.plusDays(1).atTime(7, 0)
                        .atZone(ZoneId.of("Pacific/Auckland")).toInstant()),
                service.sendClassInstant(7, monday));
    }

    @Test
    void relativeLeadUsesActualInstantAcrossZones() {
        ZoneId group = ZoneId.of("America/Los_Angeles");
        when(timetable.scheduleZone(7)).thenReturn(group);
        when(timetable.userZone(7)).thenReturn(ZoneId.of("Pacific/Auckland"));
        Lesson lesson = mock(Lesson.class);
        when(lesson.startTime()).thenReturn(LocalTime.of(23, 30));
        when(timetable.lessonsForDate(7, monday)).thenReturn(List.of(lesson));
        when(settings.get(7)).thenReturn(new ReminderSettings(7, true, 90, 15, null, null));

        Instant classStart = monday.atTime(23, 30).atZone(group).toInstant();
        assertEquals(Optional.of(classStart.minusSeconds(5400)),
                service.sendClassInstant(7, monday));
    }

    @Test
    void rejectsNormalizedMidnightAndReportsActualLead() {
        moscow();
        assertTrue(service.setDayTime(7, DayOfWeek.MONDAY, "24:00").contains("ЧЧ:ММ"));
        verify(settings, never()).setDayTime(anyLong(), any(), any());
        when(settings.get(7)).thenReturn(new ReminderSettings(7, true, 45, 15, null, null));
        assertTrue(service.clearDayTime(7, DayOfWeek.MONDAY).contains("за 45 мин"));
        verify(settings).clearDayTime(7, DayOfWeek.MONDAY);
        assertTrue(service.setLead(7, "1441").contains("0 до 1440"));
        assertTrue(service.setLead(7, "60").contains("60 мин"));
        verify(settings).setLead(7, 60);
    }
}
