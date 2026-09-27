package com.owoke.scheduler.reminder;

import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.owoke.scheduler.telegram.TelegramApiClient;
import com.owoke.scheduler.telegram.TelegramKeyboards;

class MorningReminderRunnerTest {
    private static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");
    private final ReminderSettingsRepository settings = mock(ReminderSettingsRepository.class);
    private final MorningReminderService reminders = mock(MorningReminderService.class);
    private final TelegramApiClient telegram = mock(TelegramApiClient.class);
    private final LocalDate monday = LocalDate.of(2026, 9, 28);

    private MorningReminderRunner at(String instant) {
        return new MorningReminderRunner(settings, reminders, telegram,
                Clock.fixed(Instant.parse(instant), MOSCOW));
    }

    private void active(long scheduleId) {
        when(settings.enabled()).thenReturn(List.of(
                new ReminderSettings(7, true, 120, 15, null, null)));
        when(reminders.activeScheduleId(7)).thenReturn(scheduleId);
        when(reminders.scheduleZone(7)).thenReturn(MOSCOW);
        when(reminders.userZone(7)).thenReturn(MOSCOW);
    }

    @Test
    void sendsTomorrowClassBeforeMidnight() throws Exception {
        active(11);
        when(reminders.sendClassInstant(7, monday))
                .thenReturn(Optional.of(Instant.parse("2026-09-27T20:00:00Z")));
        when(reminders.today(7, monday)).thenReturn("Monday schedule");

        at("2026-09-27T20:30:00Z").sendDueReminders();

        verify(telegram).sendMessage(7L, "Monday schedule",
                TelegramKeyboards.morningTrip(monday.minusDays(1)));
        verify(settings).markSent(7, 11, monday, ReminderKind.CLASS);
    }

    @Test
    void switchingGroupsCanSendNewScheduleWithinSameWindow() throws Exception {
        active(22);
        when(settings.wasSent(7, 11, monday, ReminderKind.CLASS)).thenReturn(true);
        when(reminders.sendClassInstant(7, monday))
                .thenReturn(Optional.of(Instant.parse("2026-09-28T06:00:00Z")));
        when(reminders.today(7, monday)).thenReturn("New group");

        at("2026-09-28T06:30:00Z").sendDueReminders();

        verify(settings).wasSent(7, 22, monday, ReminderKind.CLASS);
        verify(settings).markSent(7, 22, monday, ReminderKind.CLASS);
        verify(telegram).sendMessage(eq(7L), eq("New group"), anyMap());
    }

    @Test
    void freeDayAndClassFromSameGroupDateUseDifferentKeys() throws Exception {
        active(11);
        when(reminders.sendClassInstant(7, monday))
                .thenReturn(Optional.of(Instant.parse("2026-09-27T20:00:00Z")));
        when(reminders.sendFreeDayInstant(7, monday.minusDays(1)))
                .thenReturn(Optional.of(Instant.parse("2026-09-27T20:00:00Z")));
        when(reminders.today(7, monday)).thenReturn("Tuesday locally");
        when(reminders.freeDay(7, monday.minusDays(1))).thenReturn("Monday free");

        at("2026-09-27T20:30:00Z").sendDueReminders();

        verify(settings).markSent(7, 11, monday, ReminderKind.CLASS);
        verify(settings).markSent(7, 11, monday.minusDays(1), ReminderKind.FREE);
        verify(telegram).sendMessage(eq(7L), eq("Tuesday locally"), anyMap());
        verify(telegram).sendMessage(eq(7L), eq("Monday free"), anyMap());
    }

    @Test
    void expiredWindowDoesNotSend() throws Exception {
        active(11);
        when(reminders.sendClassInstant(7, monday))
                .thenReturn(Optional.of(Instant.parse("2026-09-28T06:00:00Z")));

        at("2026-09-28T08:00:01Z").sendDueReminders();

        verifyNoInteractions(telegram);
        verify(settings, never()).markSent(anyLong(), anyLong(), any(), any());
    }

    @Test
    void failedDeliveryDoesNotMarkSent() throws Exception {
        active(11);
        when(reminders.sendClassInstant(7, monday))
                .thenReturn(Optional.of(Instant.parse("2026-09-28T06:00:00Z")));
        when(reminders.today(7, monday)).thenReturn("Monday schedule");
        when(telegram.sendMessage(eq(7L), anyString(), anyMap()))
                .thenThrow(new IllegalStateException("offline"));

        at("2026-09-28T06:30:00Z").sendDueReminders();

        verify(settings, never()).markSent(anyLong(), anyLong(), any(), any());
    }
}
