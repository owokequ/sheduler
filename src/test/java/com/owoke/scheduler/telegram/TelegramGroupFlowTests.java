package com.owoke.scheduler.telegram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.owoke.scheduler.commute.CommuteService;
import com.owoke.scheduler.group.GroupService;
import com.owoke.scheduler.group.GroupInfo;
import com.owoke.scheduler.group.JoinRequest;
import com.owoke.scheduler.group.Member;
import com.owoke.scheduler.group.Role;
import com.owoke.scheduler.reminder.MorningReminderService;
import com.owoke.scheduler.timetable.TimetableService;

import tools.jackson.databind.json.JsonMapper;

class TelegramGroupFlowTests {
    private final TelegramApiClient api = mock(TelegramApiClient.class);
    private final BotUiStateRepository states = mock(BotUiStateRepository.class);
    private final TimetableService timetable = mock(TimetableService.class);
    private final GroupService groups = mock(GroupService.class);
    private final TelegramUpdateHandler handler = new TelegramUpdateHandler(api, states,
            timetable, mock(CommuteService.class), mock(MorningReminderService.class), groups);

    @BeforeEach
    void setUp() throws Exception {
        when(timetable.hasAccess(10)).thenReturn(true);
        when(timetable.scheduleZone(10)).thenReturn(ZoneId.of("Europe/Moscow"));
        when(timetable.userZone(10)).thenReturn(ZoneId.of("Europe/Moscow"));
        when(groups.userZone(10)).thenReturn(ZoneId.of("Europe/Moscow"));
        when(states.find(10)).thenReturn(new BotUiState(BotScreen.MAIN,
                null, null, 50L, true));
        when(api.sendMessage(eq(10L), anyString(), anyMap())).thenReturn(51L);
    }

    @Test
    void invitationRegistersUserBeforeRequestAndShowsPendingGroup() throws Exception {
        String token = "0123456789abcdef0123456789abcdef";
        when(groups.requestJoin(10, token)).thenReturn(
                new JoinRequest(4, 2, "Физики", 10, "PENDING", "Аня"));

        message("/start g_" + token);

        var order = inOrder(timetable, groups);
        order.verify(timetable).registerIfNeeded(eq(10L), eq("Аня"), any());
        order.verify(groups).requestJoin(10, token);
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(api).sendMessage(eq(10L), sent.capture(), anyMap());
        assertThat(sent.getValue()).contains("Физики", "Заявка");
    }

    @Test
    void requestCallbackRechecksOwnerEvenFromNotificationOutsideCurrentScreen()
            throws Exception {
        callback("grp:a:7", 77);

        verify(groups).approve(10, 7);
        verify(api).clearInlineKeyboard(10, 77);
    }

    @Test
    void staleGroupButtonCannotMutateMembership() throws Exception {
        callback("grp:do_archive", 77);

        verify(groups, never()).archive(anyLong());
    }

    @Test
    void memberCannotOpenAddFlowFromOldButton() throws Exception {
        when(timetable.canEdit(10)).thenReturn(false);

        callback("add", 50);

        verify(timetable, never()).beginLessonEntry(anyLong(), any(), any());
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(api).editMessageText(eq(10L), eq(50L), sent.capture(), anyMap());
        assertThat(sent.getValue()).contains("староста или редактор");
    }

    @Test
    void transferRequiresASecondCurrentScreenClick() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(groups.members(10)).thenReturn(List.of(
                new Member(10, Role.OWNER, true, "Аня"),
                new Member(20, Role.MEMBER, true, "Лиза")));
        callback("grp:transfer:8:20", 50);

        verify(groups, never()).transfer(anyLong(), anyLong());
        ArgumentCaptor<String> confirmation = ArgumentCaptor.forClass(String.class);
        verify(api).editMessageText(eq(10L), eq(50L), confirmation.capture(), anyMap());
        assertThat(confirmation.getValue()).contains("Передать группу", "Лиза").doesNotContain("20");
    }

    @Test
    @SuppressWarnings("unchecked")
    void transferConfirmationDisambiguatesNamesakesButKeepsStableCallback() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(groups.members(10)).thenReturn(List.of(
                new Member(10, Role.OWNER, true, "Аня"),
                new Member(20, Role.MEMBER, true, "Лиза"),
                new Member(21, Role.MEMBER, true, "лиза")));

        callback("grp:transfer:8:20", 50);

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Map<String, Object>> keyboard = ArgumentCaptor.forClass(Map.class);
        verify(api).editMessageText(eq(10L), eq(50L), text.capture(), keyboard.capture());
        var rows = (List<List<Map<String, String>>>) keyboard.getValue().get("inline_keyboard");
        assertThat(text.getValue()).contains("Лиза (20)");
        assertThat(rows.stream().flatMap(List::stream).map(button -> button.get("callback_data")))
                .contains("grp:do_transfer:8:20");
    }

    @Test
    @SuppressWarnings("unchecked")
    void memberActionsShowNamesWhileKeepingUserIdsInCallbacks() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(groups.members(10)).thenReturn(List.of(
                new Member(10, Role.OWNER, true, "Аня"),
                new Member(20, Role.MEMBER, true, "Лиза")));

        callback("grp:members:8:0", 50);

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Map<String, Object>> keyboard = ArgumentCaptor.forClass(Map.class);
        verify(api).editMessageText(eq(10L), eq(50L), text.capture(), keyboard.capture());
        var rows = (List<List<Map<String, String>>>) keyboard.getValue().get("inline_keyboard");
        var buttons = rows.stream().flatMap(List::stream).toList();
        assertThat(text.getValue()).contains("Лиза —").doesNotContain("Пользователь 20");
        assertThat(buttons).extracting(button -> button.get("text"))
                .contains("Редактор Лиза", "Исключить Лиза", "Передать старосту → Лиза")
                .doesNotContain("Редактор 20", "Исключить 20", "Передать старосту → 20");
        assertThat(buttons).extracting(button -> button.get("callback_data"))
                .contains("grp:edit:8:20", "grp:kick:8:20", "grp:transfer:8:20");
    }

    @Test
    @SuppressWarnings("unchecked")
    void duplicateMemberNamesAreDisambiguatedOnListAndButtons() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(groups.members(10)).thenReturn(List.of(
                new Member(10, Role.OWNER, true, "Аня"),
                new Member(20, Role.MEMBER, true, "Лиза"),
                new Member(21, Role.EDITOR, true, "лиза"),
                new Member(22, Role.MEMBER, true, "Артём")));

        callback("grp:members:8:0", 50);

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Map<String, Object>> keyboard = ArgumentCaptor.forClass(Map.class);
        verify(api).editMessageText(eq(10L), eq(50L), text.capture(), keyboard.capture());
        var rows = (List<List<Map<String, String>>>) keyboard.getValue().get("inline_keyboard");
        var labels = rows.stream().flatMap(List::stream).map(button -> button.get("text")).toList();
        assertThat(text.getValue()).contains("Лиза (20)", "лиза (21)", "Артём —");
        assertThat(labels).contains("Редактор Лиза (20)", "Читатель лиза (21)",
                "Исключить Артём").doesNotContain("Исключить Артём (22)");
    }

    @Test
    @SuppressWarnings("unchecked")
    void pendingRequestsShowNamesAndUseRequestIdsOnlyInCallbacks() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(groups.pendingRequests(10)).thenReturn(List.of(
                new JoinRequest(1, 8, "Физики", 20, "PENDING", "Лиза"),
                new JoinRequest(2, 8, "Физики", 21, "PENDING", "лиза"),
                new JoinRequest(3, 8, "Физики", 22, "PENDING", "Артём")));

        callback("grp:requests:8:0", 50);

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Map<String, Object>> keyboard = ArgumentCaptor.forClass(Map.class);
        verify(api).editMessageText(eq(10L), eq(50L), text.capture(), keyboard.capture());
        var rows = (List<List<Map<String, String>>>) keyboard.getValue().get("inline_keyboard");
        var buttons = rows.stream().flatMap(List::stream).toList();
        assertThat(text.getValue()).contains("Лиза (20)", "лиза (21)", "Артём")
                .doesNotContain("Пользователь 20");
        assertThat(buttons).extracting(button -> button.get("text"))
                .contains("✅ Лиза (20)", "❌ лиза (21)", "✅ Артём");
        assertThat(buttons).extracting(button -> button.get("callback_data"))
                .contains("grp:a:1", "grp:r:2", "grp:a:3");
    }

    @Test
    void staleMemberButtonDoesNotOpenConfirmation() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(groups.members(10)).thenReturn(List.of(new Member(10, Role.OWNER, true, "Аня")));

        callback("grp:kick:8:20", 50);

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(api).editMessageText(eq(10L), eq(50L), text.capture(), anyMap());
        assertThat(text.getValue()).contains("Действие устарело");
        verify(groups, never()).kick(anyLong(), anyLong());
    }

    @Test
    void leaveRequiresConfirmation() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));

        callback("grp:leave:8", 50);

        verify(groups, never()).leave(anyLong());
        ArgumentCaptor<String> confirmation = ArgumentCaptor.forClass(String.class);
        verify(api).editMessageText(eq(10L), eq(50L), confirmation.capture(), anyMap());
        assertThat(confirmation.getValue()).contains("повторного вступления");
    }

    @Test
    void oldGroupActionCannotAffectNewGroup() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(9)));

        callback("grp:do_archive:8", 50);

        verify(groups, never()).archive(anyLong());
    }

    @Test
    void memberIdAboveIntegerRangeCanBePromoted() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));

        callback("grp:edit:8:5431058240", 50);

        verify(groups).setRole(10, 5431058240L, Role.EDITOR);
    }

    @Test
    void groupCreationDefaultsToMoscowEvenWhenPersonalZoneDiffers() throws Exception {
        when(states.find(10)).thenReturn(new BotUiState(BotScreen.GROUP_NAME_INPUT,
                null, null, 50L, true));
        when(groups.userZone(10)).thenReturn(ZoneId.of("Asia/Yekaterinburg"));
        when(groups.createGroup(eq(10L), eq("Физики"), any()))
                .thenReturn(group(8));

        message("Физики");

        verify(groups).createGroup(10, "Физики", ZoneId.of("Europe/Moscow"));
    }

    @Test
    void failedGetMeDoesNotRotateInvite() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(api.botUsername()).thenThrow(new IllegalStateException("offline"));

        callback("grp:rotate:8", 50);
        verify(groups, never()).rotateInvite(anyLong());
    }

    @Test
    void botNameIsKnownBeforeInvitationIsRotated() throws Exception {
        when(groups.groupForUser(10)).thenReturn(Optional.of(group(8)));
        when(api.botUsername()).thenReturn("scheduler_bot");
        when(groups.rotateInvite(10)).thenReturn(group(8));

        callback("grp:rotate:8", 50);

        var order = inOrder(api, groups);
        order.verify(api).botUsername();
        order.verify(groups).rotateInvite(10);
    }

    @Test
    void invalidInvitationIsNotSentToService() throws Exception {
        message("/start g_bad!");

        verify(groups, never()).requestJoin(anyLong(), anyString());
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(api).sendMessage(eq(10L), sent.capture(), anyMap());
        assertThat(sent.getValue()).contains("неверна");
    }

    @Test
    @SuppressWarnings("unchecked")
    void archivedGroupsUseStableIdsForRestoreSelection() throws Exception {
        when(groups.archivedGroups(10)).thenReturn(List.of(
                new GroupInfo(8, "Первая", 10, 100, ZoneId.of("Europe/Moscow"), "a", true),
                new GroupInfo(9, "Вторая", 10, 101, ZoneId.of("Europe/Moscow"), "b", true)));
        callback("grp:archives:0", 50);

        ArgumentCaptor<Map<String, Object>> keyboard = ArgumentCaptor.forClass(Map.class);
        verify(api).editMessageText(eq(10L), eq(50L), anyString(), keyboard.capture());
        var rows = (List<List<Map<String, String>>>) keyboard.getValue().get("inline_keyboard");
        assertThat(rows.stream().flatMap(List::stream).map(button -> button.get("callback_data")))
                .contains("grp:restore:8", "grp:restore:9");
    }

    private void message(String text) throws Exception {
        String update = "{\"message\":{\"message_id\":60,\"chat\":{\"id\":10,\"type\":\"private\"},"
                + "\"from\":{\"id\":10,\"first_name\":\"Аня\"},\"text\":\"" + text + "\"}}";
        handler.handle(new JsonMapper().readTree(update));
    }

    private void callback(String data, long messageId) throws Exception {
        String update = "{\"callback_query\":{\"id\":\"cb\",\"from\":{\"id\":10},"
                + "\"message\":{\"message_id\":" + messageId + ",\"chat\":{\"id\":10,"
                + "\"type\":\"private\"}},\"data\":\"" + data + "\"}}";
        handler.handle(new JsonMapper().readTree(update));
    }

    private GroupInfo group(long id) {
        return new GroupInfo(id, "Физики", 10, 100,
                ZoneId.of("Europe/Moscow"), "0123456789abcdef0123456789abcdef", false);
    }
}
