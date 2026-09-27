package com.owoke.scheduler.reminder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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

    @Test
    void relativeTimeRetainsPreviousDateAndLegacyTime() {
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
    void dayOverrideUsesScheduleDateAndSkipsLessons() {
        when(settings.dayTime(7, DayOfWeek.MONDAY)).thenReturn(Optional.of(LocalTime.of(0, 30)));

        assertEquals(Optional.of(monday.atTime(0, 30)), service.sendDateTime(7, monday));
        verifyNoInteractions(timetable);
    }

    @Test
    void rejectsNormalizedMidnightAndReportsActualLead() {
        assertTrue(service.setDayTime(7, DayOfWeek.MONDAY, "24:00").contains("ЧЧ:ММ"));
        verify(settings, never()).setDayTime(anyLong(), any(), any());
        when(settings.get(7)).thenReturn(new ReminderSettings(7, true, 45, 15, null, null));
        assertTrue(service.clearDayTime(7, DayOfWeek.MONDAY).contains("за 45 мин"));
        verify(settings).clearDayTime(7, DayOfWeek.MONDAY);
    }
}
