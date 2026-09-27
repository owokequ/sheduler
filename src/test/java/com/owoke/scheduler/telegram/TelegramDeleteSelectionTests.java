package com.owoke.scheduler.telegram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.owoke.scheduler.commute.CommuteService;
import com.owoke.scheduler.group.GroupService;
import com.owoke.scheduler.reminder.MorningReminderService;
import com.owoke.scheduler.timetable.Lesson;
import com.owoke.scheduler.timetable.TimetableService;
import com.owoke.scheduler.timetable.WeekParity;
import com.owoke.scheduler.timetable.WeekType;

import tools.jackson.databind.json.JsonMapper;

class TelegramDeleteSelectionTests {
    private static final long USER = 10;
    private static final long CHAT = 10;
    private static final long MESSAGE = 50;

    private final TelegramApiClient api = mock(TelegramApiClient.class);
    private final BotUiStateRepository states = mock(BotUiStateRepository.class);
    private final TimetableService timetable = mock(TimetableService.class);
    private final TelegramUpdateHandler handler = new TelegramUpdateHandler(api, states,
            timetable, mock(CommuteService.class), mock(MorningReminderService.class),
            mock(GroupService.class));

    @BeforeEach
    void deleteListIsCurrentScreen() {
        when(timetable.hasAccess(USER)).thenReturn(true);
        when(states.find(USER)).thenReturn(new BotUiState(BotScreen.DELETE_LIST, 1,
                null, MESSAGE, true));
    }

    @Test
    void callbackUsesLessonIdEvenWhenListOrderChanges() throws Exception {
        Lesson selected = lesson(20, DayOfWeek.MONDAY);
        Lesson insertedBefore = lesson(30, DayOfWeek.MONDAY);
        Map<String, Object> keyboard = TelegramKeyboards.deleteList(List.of(selected));
        assertThat(callbackData(keyboard, 0)).isEqualTo("delete_lesson:20");
        when(timetable.lessonsForDay(USER, DayOfWeek.MONDAY))
                .thenReturn(List.of(insertedBefore, selected));
        when(timetable.findLesson(USER, 20)).thenReturn(Optional.of(selected));

        callback("delete_lesson:20");

        ArgumentCaptor<BotUiState> saved = ArgumentCaptor.forClass(BotUiState.class);
        verify(states).save(eq(USER), saved.capture());
        assertThat(saved.getValue().screen()).isEqualTo(BotScreen.DELETE_CONFIRM);
        assertThat(saved.getValue().pendingDeleteId()).isEqualTo(20);
        verify(timetable, never()).deleteLesson(anyLong(), anyLong());
    }

    @Test
    void removedLessonRefreshesListInsteadOfSelectingAnother() throws Exception {
        when(timetable.findLesson(USER, 20)).thenReturn(Optional.empty());
        when(timetable.lessonsForDay(USER, DayOfWeek.MONDAY))
                .thenReturn(List.of(lesson(30, DayOfWeek.MONDAY)));

        callback("delete_lesson:20");

        assertRefreshedList();
    }

    @Test
    void OtherUsersLessonCannotBeSelected() throws Exception {
        // findLesson enforces schedule ownership; this ID exists for another owner.
        when(timetable.findLesson(USER, 99)).thenReturn(Optional.empty());
        when(timetable.lessonsForDay(USER, DayOfWeek.MONDAY))
                .thenReturn(List.of(lesson(30, DayOfWeek.MONDAY)));

        callback("delete_lesson:99");

        verify(timetable).findLesson(USER, 99);
        assertRefreshedList();
    }

    @Test
    void lessonFromAnotherDayCannotBeSelected() throws Exception {
        when(timetable.findLesson(USER, 20))
                .thenReturn(Optional.of(lesson(20, DayOfWeek.TUESDAY)));
        when(timetable.lessonsForDay(USER, DayOfWeek.MONDAY))
                .thenReturn(List.of(lesson(30, DayOfWeek.MONDAY)));

        callback("delete_lesson:20");

        assertRefreshedList();
    }

    @Test
    void legacyPositionCallbackRefreshesList() throws Exception {
        when(timetable.lessonsForDay(USER, DayOfWeek.MONDAY))
                .thenReturn(List.of(lesson(30, DayOfWeek.MONDAY)));

        callback("pick:1");

        verify(timetable, never()).findLesson(anyLong(), anyLong());
        assertRefreshedList();
    }

    private void assertRefreshedList() {
        ArgumentCaptor<BotUiState> saved = ArgumentCaptor.forClass(BotUiState.class);
        verify(states).save(eq(USER), saved.capture());
        assertThat(saved.getValue().screen()).isEqualTo(BotScreen.DELETE_LIST);
        assertThat(saved.getValue().pendingDeleteId()).isNull();
        verify(timetable, never()).deleteLesson(anyLong(), anyLong());
    }

    private void callback(String data) throws Exception {
        String update = "{\"callback_query\":{\"id\":\"cb\",\"from\":{\"id\":10},"
                + "\"message\":{\"message_id\":50,\"chat\":{\"id\":10,"
                + "\"type\":\"private\"}},\"data\":\"" + data + "\"}}";
        handler.handle(new JsonMapper().readTree(update));
    }

    @SuppressWarnings("unchecked")
    private String callbackData(Map<String, Object> keyboard, int row) {
        var rows = (List<List<Map<String, String>>>) keyboard.get("inline_keyboard");
        return rows.get(row).get(0).get("callback_data");
    }

    private Lesson lesson(long id, DayOfWeek day) {
        return new Lesson(id, day, WeekType.EVERY, LocalTime.of(9, 0),
                LocalTime.of(10, 30), "Математика", null, 1, 18, WeekParity.EVERY);
    }
}
