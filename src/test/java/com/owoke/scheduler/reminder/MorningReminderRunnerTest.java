package com.owoke.scheduler.reminder;

import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.owoke.scheduler.telegram.TelegramApiClient;
import com.owoke.scheduler.telegram.TelegramKeyboards;

class MorningReminderRunnerTest {
    private final ReminderSettingsRepository settings = mock(ReminderSettingsRepository.class);
    private final MorningReminderService reminders = mock(MorningReminderService.class);
    private final TelegramApiClient telegram = mock(TelegramApiClient.class);
    private final LocalDate monday = LocalDate.of(2026, 9, 28);

    private MorningReminderRunner at(String instant) {
        return new MorningReminderRunner(settings, reminders, telegram,
                Clock.fixed(Instant.parse(instant), MorningReminderService.MOSCOW));
    }

    @Test
    void sendsTomorrowScheduleOnPreviousEveningAndMarksScheduleDate() throws Exception {
        when(settings.enabled()).thenReturn(List.of(new ReminderSettings(7, true, 120, 15, null, null)));
        when(reminders.sendDateTime(7, monday)).thenReturn(Optional.of(monday.minusDays(1).atTime(23, 0)));
        when(reminders.today(7, monday)).thenReturn("Monday schedule");

        at("2026-09-27T20:30:00Z").sendDueReminders();

        verify(telegram).sendMessage(7L, "Monday schedule",
                TelegramKeyboards.morningTrip(monday.minusDays(1)));
        verify(settings).markSent(7, monday);
    }

    @Test
    void sendsYesterdayScheduleWithinWindowAfterMidnight() throws Exception {
        LocalDate sunday = monday.minusDays(1);
        when(settings.enabled()).thenReturn(List.of(new ReminderSettings(7, true, 120, 15, null, null)));
        when(reminders.sendDateTime(7, sunday)).thenReturn(Optional.of(sunday.atTime(23, 30)));
        when(reminders.today(7, sunday)).thenReturn("Sunday schedule");

        at("2026-09-27T21:30:00Z").sendDueReminders();

        verify(telegram).sendMessage(7L, "Sunday schedule", TelegramKeyboards.morningTrip(monday));
        verify(settings).markSent(7, sunday);
    }

    @Test
    void expiredWindowDoesNotSendAndAlreadySentDateIsSkipped() throws Exception {
        when(settings.enabled()).thenReturn(List.of(new ReminderSettings(7, true, 120, 15, null, monday.minusDays(1))));
        when(settings.wasSent(7, monday.minusDays(1))).thenReturn(true);
        when(reminders.sendDateTime(7, monday)).thenReturn(Optional.of(monday.atTime(9, 0)));

        at("2026-09-28T09:00:01Z").sendDueReminders(); // 12:00:01 Moscow

        verifyNoInteractions(telegram);
        verify(settings, never()).markSent(anyLong(), any());
        verify(reminders, never()).sendDateTime(7, monday.minusDays(1));
    }

    @Test
    void sentScheduleDateIsNotSentAgain() throws Exception {
        when(settings.enabled()).thenReturn(List.of(new ReminderSettings(7, true, 120, 15, null, monday)));
        when(settings.wasSent(7, monday)).thenReturn(true);

        at("2026-09-28T06:30:00Z").sendDueReminders();

        verify(reminders, never()).sendDateTime(7, monday);
        verifyNoInteractions(telegram);
        verify(settings, never()).markSent(anyLong(), any());
    }

    @Test
    void overlappingDatesAdvanceSentWatermarkInScheduleOrder() throws Exception {
        LocalDate sunday = monday.minusDays(1);
        when(settings.enabled()).thenReturn(List.of(new ReminderSettings(7, true, 120, 15, null, null)));
        when(reminders.sendDateTime(7, sunday)).thenReturn(Optional.of(sunday.atTime(23, 0)));
        when(reminders.sendDateTime(7, monday)).thenReturn(Optional.of(sunday.atTime(23, 0)));
        when(reminders.today(7, sunday)).thenReturn("Sunday schedule");
        when(reminders.today(7, monday)).thenReturn("Monday schedule");

        at("2026-09-27T20:30:00Z").sendDueReminders();

        var order = inOrder(settings);
        order.verify(settings).markSent(7, sunday);
        order.verify(settings).markSent(7, monday);
        verify(telegram).sendMessage(7L, "Sunday schedule", TelegramKeyboards.morningTrip(sunday));
        verify(telegram).sendMessage(7L, "Monday schedule", TelegramKeyboards.morningTrip(sunday));
    }

    @Test
    void tomorrowSentFirstDoesNotSuppressTodaysLaterOverrideOrRepeat() throws Exception {
        LocalDate sunday = monday.minusDays(1);
        Set<LocalDate> delivered = new HashSet<>();
        when(settings.enabled()).thenReturn(List.of(new ReminderSettings(7, true, 120, 15, null, monday)));
        when(settings.wasSent(eq(7L), any(LocalDate.class)))
                .thenAnswer(invocation -> delivered.contains(invocation.getArgument(1)));
        doAnswer(invocation -> {
            delivered.add(invocation.getArgument(1));
            return null;
        }).when(settings).markSent(eq(7L), any(LocalDate.class));
        when(reminders.sendDateTime(7, sunday)).thenReturn(Optional.of(sunday.atTime(23, 30)));
        when(reminders.sendDateTime(7, monday)).thenReturn(Optional.of(sunday.atTime(23, 0)));
        when(reminders.today(7, sunday)).thenReturn("Sunday schedule");
        when(reminders.today(7, monday)).thenReturn("Monday schedule");

        at("2026-09-27T20:00:00Z").sendDueReminders();
        at("2026-09-27T20:30:00Z").sendDueReminders();
        at("2026-09-27T20:31:00Z").sendDueReminders();

        verify(settings).markSent(7, monday);
        verify(settings).markSent(7, sunday);
        verify(telegram).sendMessage(7L, "Monday schedule", TelegramKeyboards.morningTrip(sunday));
        verify(telegram).sendMessage(7L, "Sunday schedule", TelegramKeyboards.morningTrip(sunday));
        verifyNoMoreInteractions(telegram);
    }

    @Test
    void failedDeliveryDoesNotAdvanceLastSentDate() throws Exception {
        when(settings.enabled()).thenReturn(List.of(new ReminderSettings(7, true, 120, 15, null, null)));
        when(reminders.sendDateTime(7, monday)).thenReturn(Optional.of(LocalDateTime.of(2026, 9, 28, 9, 0)));
        when(reminders.today(7, monday)).thenReturn("Monday schedule");
        when(telegram.sendMessage(eq(7L), anyString(), anyMap())).thenThrow(new IllegalStateException("offline"));

        at("2026-09-28T06:30:00Z").sendDueReminders();

        verify(settings, never()).markSent(anyLong(), any());
    }
}
