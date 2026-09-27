package com.owoke.scheduler.telegram;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.DateTimeException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.owoke.scheduler.commute.CommuteService;
import com.owoke.scheduler.group.GroupInfo;
import com.owoke.scheduler.group.GroupDisplayNames;
import com.owoke.scheduler.group.GroupService;
import com.owoke.scheduler.group.JoinRequest;
import com.owoke.scheduler.group.Member;
import com.owoke.scheduler.group.Role;
import com.owoke.scheduler.reminder.MorningReminderService;
import com.owoke.scheduler.timetable.Lesson;
import com.owoke.scheduler.timetable.TimetableService;
import com.owoke.scheduler.timetable.WeekMode;
import com.owoke.scheduler.timetable.WeekType;

import tools.jackson.databind.JsonNode;

@Component
public class TelegramUpdateHandler {
    private static final Logger log = LoggerFactory.getLogger(TelegramUpdateHandler.class);
    private static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final String LESSON_PROMPT = "Напиши время начала, окончания и название пары.\n"
            + "Пример: 09:00 10:30 Математика | 305\nАудитория необязательна.";

    private final BotUiStateRepository uiStates;
    private final TelegramApiClient api;
    private final TimetableService timetable;
    private final CommuteService commute;
    private final MorningReminderService reminders;
    private final GroupService groups;
    public TelegramUpdateHandler(TelegramApiClient api, BotUiStateRepository uiStates,
            TimetableService timetable, CommuteService commute,
            MorningReminderService reminders, GroupService groups) {
        this.api = api;
        this.uiStates = uiStates;
        this.timetable = timetable;
        this.commute = commute;
        this.reminders = reminders;
        this.groups = groups;
    }

    public void handle(JsonNode update) throws Exception {
        // Кнопка под сообщением приходит как callback_query, введённый текст — как message.
        JsonNode callback = update.path("callback_query");
        if (!callback.isMissingNode()) {
            handleCallback(callback);
            return;
        }
        JsonNode message = update.path("message");
        if (message.isMissingNode()
                || !"private".equals(message.path("chat").path("type").asString())) {
            return;
        }
        if (message.path("text").isMissingNode()) {
            return;
        }
        long userId = message.path("from").path("id").asLong();
        if (userId <= 0) {
            return;
        }
        long chatId = message.path("chat").path("id").asLong();
        long inputId = message.path("message_id").asLong();
        String text = message.path("text").asString().trim();

        if ("/start".equals(text) || text.startsWith("/start ")) {
            boolean created = timetable.registerIfNeeded(userId,
                    message.path("from").path("first_name").asString(), LocalDate.now(MOSCOW));
            timetable.cancelLessonEntry(userId);
            if (text.startsWith("/start g_")) {
                String token = text.substring("/start g_".length()).trim();
                if (!token.matches("[A-Za-z0-9_-]{8,48}")) {
                    showGroup(userId, chatId, inputId, "Ссылка приглашения неверна.");
                    return;
                }
                try {
                    JoinRequest request = groups.requestJoin(userId, token);
                    showGroup(userId, chatId, inputId,
                            "Заявка в «" + request.groupName() + "» отправлена старосте.");
                } catch (IllegalArgumentException | IllegalStateException e) {
                    showGroup(userId, chatId, inputId, e.getMessage());
                }
                return;
            }
            String intro = created
                    ? "Твоё личное расписание создано. Выбери действие кнопками ниже."
                    : "Выбери действие кнопками ниже.";
            showMain(userId, chatId, inputId, intro);
            return;
        }
        if (!timetable.hasAccess(userId)) {
            api.sendMessage(chatId, "Отправь /start, чтобы создать личное расписание.");
            return;
        }
        BotUiState state = uiStates.find(userId);
        handleAction(userId, chatId, inputId, text, state);
    }

    private void handleAction(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        if (TelegramKeyboards.MENU.equals(text) || TelegramKeyboards.CANCEL.equals(text)
                || "/menu".equals(text) || "/cancel".equals(text)) {
            timetable.cancelLessonEntry(userId);
            showMain(userId, chatId, inputId, "Главное меню");
        } else if (TelegramKeyboards.TODAY.equals(text) || "/today".equals(text)) {
            show(userId, chatId, inputId,
                    reminders.today(userId, LocalDate.now(timetable.scheduleZone(userId))),
                    TelegramKeyboards.main(timetable.canEdit(userId)),
                    BotScreen.MAIN, null, null, "📅");
        } else if (TelegramKeyboards.SCHEDULE.equals(text) || "/schedule".equals(text)) {
            showDaySelect(userId, chatId, inputId);
        } else if (TelegramKeyboards.ADD.equals(text) || "/add".equals(text)) {
            if (timetable.canEdit(userId)) showAddDay(userId, chatId, inputId);
            else showMain(userId, chatId, inputId, "Добавлять пары может староста или редактор.");
        } else if (TelegramKeyboards.GROUP.equals(text) || "/group".equals(text)) {
            showGroup(userId, chatId, inputId, null);
        } else if (TelegramKeyboards.COMMUTE.equals(text) || "/trip".equals(text)) {
            showCommute(userId, chatId, inputId, null);
        } else if (TelegramKeyboards.SETTINGS.equals(text) || "/settings".equals(text)) {
            showSettings(userId, chatId, inputId, null);
        } else if ("/help".equals(text)) {
            show(userId, chatId, inputId,
                    "Команды доступны через кнопку Menu под полем ввода.\n"
                            + "Расписание и поездки открываются также кнопками ниже.\n"
                            + "Чтобы задать начало семестра: /setsemester ГГГГ-ММ-ДД",
                    TelegramKeyboards.main(timetable.canEdit(userId)),
                    BotScreen.MAIN, null, null, "ℹ️");
        } else if ("/setsemester".equals(text) || text.startsWith("/setsemester ")) {
            if (!timetable.canEdit(userId)) {
                showSettings(userId, chatId, inputId, "Начало семестра меняет староста или редактор.");
                return;
            }
            String[] parts = text.split("\\s+");
            String answer = parts.length == 2
                    ? timetable.setSemesterStart(userId, parts[1])
                    : "Формат: /setsemester ГГГГ-ММ-ДД";
            showSettings(userId, chatId, inputId, answer);
        } else if ("/setweek".equals(text)) {
            showSettings(userId, chatId, inputId,
                    "Чётность считается от первой недели семестра. Укажи её дату в настройках.");
        } else {
            handleScreen(userId, chatId, inputId, text, state);
        }
    }

    private void handleScreen(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        switch (state.screen()) {
            case MAIN -> showMain(userId, chatId, inputId,
                    "Выбери действие кнопками ниже.");
            case DAY_SELECT -> {
                int day = TelegramKeyboards.dayNumber(text);
                if (day > 0) {
                    showDay(userId, chatId, inputId, day, null);
                } else {
                    showDaySelect(userId, chatId, inputId);
                }
            }
            case DAY_VIEW -> handleDayView(userId, chatId, inputId, text, state);
            case ADD_DAY -> {
                if (!timetable.canEdit(userId)) {
                    showMain(userId, chatId, inputId, "Право редактирования расписания изменилось.");
                    return;
                }
                int day = TelegramKeyboards.dayNumber(text);
                if (day == 0) {
                    showAddDay(userId, chatId, inputId);
                } else if (timetable.isCommonSchedule(userId)) {
                    beginLesson(userId, chatId, inputId, day, WeekType.EVERY);
                } else {
                    show(userId, chatId, inputId, "На каких неделях проходит пара?",
                            TelegramKeyboards.weeks(), BotScreen.ADD_WEEK, day, null, null);
                }
            }
            case ADD_WEEK -> handleAddWeek(userId, chatId, inputId, text, state);
            case LESSON_INPUT -> handleLessonInput(userId, chatId, inputId, text, state);
            case DELETE_LIST -> handleDeleteList(userId, chatId, inputId, text, state);
            case DELETE_CONFIRM -> handleDeleteConfirm(userId, chatId, inputId, text, state);
            case SETTINGS -> handleSettings(userId, chatId, inputId, text);
            case MODE_SELECT -> handleMode(userId, chatId, inputId, text);
            case SEMESTER_INPUT -> handleSemesterInput(userId, chatId, inputId, text);
            case COMMUTE -> handleCommute(userId, chatId, inputId, text);
            case REMINDER_SETTINGS -> handleReminderSettings(userId, chatId, inputId, text);
            case REMINDER_DAY_SELECT -> handleReminderDaySelect(userId, chatId, inputId, text);
            case REMINDER_DAY_VIEW -> handleReminderDayView(userId, chatId, inputId, text, state);
            case REMINDER_DAY_INPUT -> handleReminderDayInput(userId, chatId, inputId, text, state);
            case REMINDER_BUFFER_INPUT -> handleReminderBufferInput(userId, chatId, inputId, text);
            case REMINDER_ESTIMATE_INPUT -> handleReminderEstimateInput(userId, chatId, inputId, text);
            case REMINDER_LEAD_INPUT -> handleReminderLeadInput(userId, chatId, inputId, text);
            case GROUP -> showGroup(userId, chatId, inputId, null);
            case GROUP_NAME_INPUT -> handleGroupName(userId, chatId, inputId, text, state);
            case GROUP_ZONE_INPUT -> handleGroupZone(userId, chatId, inputId, text, state);
            case USER_ZONE_INPUT -> handleUserZone(userId, chatId, inputId, text);
            case GROUP_MEMBERS, GROUP_REQUESTS -> showGroup(userId, chatId, inputId, null);
            default -> showMain(userId, chatId, inputId, "Главное меню");
        }
    }

    private void handleDayView(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        int day = state.selectedDay();
        if (TelegramKeyboards.BACK.equals(text)) {
            showDaySelect(userId, chatId, inputId);
        } else if (TelegramKeyboards.ADD_HERE.equals(text)) {
            if (!timetable.canEdit(userId)) {
                showDay(userId, chatId, inputId, day, "Право редактирования расписания изменилось.");
                return;
            }
            if (timetable.isCommonSchedule(userId)) {
                beginLesson(userId, chatId, inputId, day, WeekType.EVERY);
            } else {
                show(userId, chatId, inputId, "На каких неделях проходит пара?",
                        TelegramKeyboards.weeks(), BotScreen.ADD_WEEK, day, null, null);
            }
        } else if (TelegramKeyboards.DELETE.equals(text)) {
            if (timetable.canEdit(userId)) showDeleteList(userId, chatId, inputId, day);
            else showDay(userId, chatId, inputId, day, "Удалять пары может староста или редактор.");
        } else {
            showDay(userId, chatId, inputId, day, null);
        }
    }

    private void handleAddWeek(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        if (TelegramKeyboards.BACK.equals(text)) {
            showAddDay(userId, chatId, inputId);
            return;
        }
        WeekType week = switch (text) {
            case TelegramKeyboards.EVERY_WEEK -> WeekType.EVERY;
            case TelegramKeyboards.ODD_WEEKS -> WeekType.ODD;
            case TelegramKeyboards.EVEN_WEEKS -> WeekType.EVEN;
            default -> null;
        };
        if (week == null) {
            show(userId, chatId, inputId, "Выбери тип недели кнопкой.",
                    TelegramKeyboards.weeks(), BotScreen.ADD_WEEK,
                    state.selectedDay(), null, null);
        } else {
            beginLesson(userId, chatId, inputId, state.selectedDay(), week);
        }
    }

    private void handleLessonInput(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        if (!timetable.canEdit(userId)) {
            timetable.cancelLessonEntry(userId);
            showMain(userId, chatId, inputId, "Право редактирования расписания изменилось.");
            return;
        }
        String answer = timetable.completeLessonEntry(userId, text);
        if (timetable.hasPendingLesson(userId)) {
            show(userId, chatId, inputId, answer + "\n\n" + LESSON_PROMPT,
                    TelegramKeyboards.input(), BotScreen.LESSON_INPUT,
                    state.selectedDay(), null, null);
        } else {
            showDay(userId, chatId, inputId, state.selectedDay(), answer);
        }
    }

    private void handleDeleteList(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        Integer day = state.selectedDay();
        if (day == null || day < 1 || day > 7) {
            showDaySelect(userId, chatId, inputId);
            return;
        }
        if (TelegramKeyboards.BACK.equals(text)) {
            showDay(userId, chatId, inputId, day, null);
            return;
        }
        List<Lesson> lessons = timetable.lessonsForDay(userId, DayOfWeek.of(day));
        int index = parseChoice(text);
        if (index < 1 || index > lessons.size()) {
            showDeleteList(userId, chatId, inputId, day);
            return;
        }
        showDeleteChoice(userId, chatId, inputId, day, lessons.get(index - 1).id());
    }

    private void showDeleteChoice(long userId, long chatId, long inputId, int day, long lessonId)
            throws Exception {
        Lesson lesson = timetable.findLesson(userId, lessonId).orElse(null);
        if (lesson == null || lesson.dayOfWeek() != DayOfWeek.of(day)) {
            showDeleteList(userId, chatId, inputId, day);
            return;
        }
        show(userId, chatId, inputId, "Удалить пару «" + lesson.subject() + "»?",
                TelegramKeyboards.confirmDelete(), BotScreen.DELETE_CONFIRM, day,
                lesson.id(), null);
    }

    private void handleDeleteConfirm(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        if (!timetable.canEdit(userId)) {
            showMain(userId, chatId, inputId, "Право редактирования расписания изменилось.");
            return;
        }
        if (TelegramKeyboards.YES_DELETE.equals(text)) {
            boolean deleted = state.pendingDeleteId() != null
                    && timetable.deleteLesson(userId, state.pendingDeleteId());
            showDay(userId, chatId, inputId, state.selectedDay(),
                    deleted ? "Пара удалена." : "Эта пара уже удалена.");
        } else {
            showDay(userId, chatId, inputId, state.selectedDay(), null);
        }
    }

    private void handleSettings(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (TelegramKeyboards.REMINDERS.equals(text)) {
            showReminderSettings(userId, chatId, inputId, null);
        } else if (TelegramKeyboards.MODE.equals(text)) {
            if (!timetable.canEdit(userId)) {
                showSettings(userId, chatId, inputId, "Режим меняет староста или редактор.");
                return;
            }
            boolean common = timetable.isCommonSchedule(userId);
            show(userId, chatId, inputId,
                    "Режим сейчас: " + (common ? TelegramKeyboards.COMMON : TelegramKeyboards.ODD_EVEN)
                            + ". Выбери режим:",
                    TelegramKeyboards.modes(), BotScreen.MODE_SELECT, null, null,
                    "⚙️");
        } else if (TelegramKeyboards.SEMESTER.equals(text)
                && !timetable.isCommonSchedule(userId)) {
            show(userId, chatId, inputId,
                    "Напиши дату понедельника первой недели в формате ГГГГ-ММ-ДД.\n"
                            + "Например: 2026-08-31",
                    TelegramKeyboards.input(), BotScreen.SEMESTER_INPUT, null, null, null);
        } else {
            showSettings(userId, chatId, inputId, null);
        }
    }

    private void handleMode(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (!timetable.canEdit(userId)) {
            showSettings(userId, chatId, inputId, "Право редактирования расписания изменилось.");
            return;
        }
        if (TelegramKeyboards.BACK.equals(text)) {
            showSettings(userId, chatId, inputId, null);
            return;
        }
        WeekMode mode = switch (text) {
            case TelegramKeyboards.COMMON -> WeekMode.COMMON;
            case TelegramKeyboards.ODD_EVEN -> WeekMode.ODD_EVEN;
            default -> null;
        };
        if (mode == null) {
            show(userId, chatId, inputId, "Выбери режим кнопкой.",
                    TelegramKeyboards.modes(), BotScreen.MODE_SELECT, null, null, null);
        } else {
            showSettings(userId, chatId, inputId, timetable.setWeekMode(userId, mode));
        }
    }

    private void handleSemesterInput(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (!timetable.canEdit(userId)) {
            showSettings(userId, chatId, inputId, "Право редактирования расписания изменилось.");
            return;
        }
        if (TelegramKeyboards.BACK.equals(text)) {
            showSettings(userId, chatId, inputId, null);
            return;
        }
        String answer = timetable.setSemesterStart(userId, text);
        if (answer.startsWith("Первая неделя семестра")) {
            showSettings(userId, chatId, inputId, answer);
        } else {
            show(userId, chatId, inputId, answer + "\nПопробуй ещё раз, например: 2026-08-31",
                    TelegramKeyboards.input(), BotScreen.SEMESTER_INPUT, null, null, null);
        }
    }

    private void handleCommute(long userId, long chatId, long inputId, String text)
            throws Exception {
        String answer;
        if (TelegramKeyboards.START_TRIP.equals(text)) {
            answer = commute.start(userId);
        } else if (TelegramKeyboards.TROLLEY.equals(text)) {
            answer = commute.markTrolley(userId);
        } else if (TelegramKeyboards.METRO.equals(text)) {
            answer = commute.markMetro(userId);
        } else if (TelegramKeyboards.ARRIVED.equals(text)) {
            answer = commute.arrive(userId);
        } else if (TelegramKeyboards.CANCEL_TRIP.equals(text)) {
            answer = commute.cancel(userId);
        } else {
            answer = null;
        }
        showCommute(userId, chatId, inputId, answer);
    }

    private void handleReminderSettings(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(text)) {
            showSettings(userId, chatId, inputId, null);
        } else if (TelegramKeyboards.TOGGLE_REMINDER.equals(text)) {
            showReminderSettings(userId, chatId, inputId, reminders.toggle(userId));
        } else if (TelegramKeyboards.REMINDER_DAYS.equals(text)) {
            showReminderDaySelect(userId, chatId, inputId);
        } else if (TelegramKeyboards.REMINDER_BUFFER.equals(text)) {
            show(userId, chatId, inputId, "Напиши, за сколько минут до пары хочешь быть в вузе.\n"
                    + "Сейчас можно указать от 0 до 60 минут.", TelegramKeyboards.input(),
                    BotScreen.REMINDER_BUFFER_INPUT, null, null, null);
        } else if (TelegramKeyboards.REMINDER_ESTIMATE.equals(text)) {
            show(userId, chatId, inputId, "Напиши примерное время дороги в минутах.\n"
                    + "Например: 60. После записи поездок бот будет использовать их.",
                    TelegramKeyboards.input(), BotScreen.REMINDER_ESTIMATE_INPUT,
                    null, null, null);
        } else if (TelegramKeyboards.REMINDER_LEAD.equals(text)) {
            show(userId, chatId, inputId,
                    "Напиши, за сколько минут до первой пары напоминать (0–1440). "
                            + "Точное время дня имеет приоритет.",
                    TelegramKeyboards.input(), BotScreen.REMINDER_LEAD_INPUT,
                    null, null, null);
        } else {
            showReminderSettings(userId, chatId, inputId, null);
        }
    }

    private void handleReminderDaySelect(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(text)) {
            showReminderSettings(userId, chatId, inputId, null);
            return;
        }
        int day = TelegramKeyboards.dayNumber(text);
        if (day == 0) {
            showReminderDaySelect(userId, chatId, inputId);
        } else {
            showReminderDay(userId, chatId, inputId, day, null);
        }
    }

    private void handleReminderDayView(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        int day = state.selectedDay();
        if (TelegramKeyboards.BACK.equals(text)) {
            showReminderDaySelect(userId, chatId, inputId);
        } else if (TelegramKeyboards.SET_DAY_TIME.equals(text)) {
            show(userId, chatId, inputId, "Напиши время сообщения по своему часовому поясу в формате ЧЧ:ММ.\n"
                    + "Например: 06:30", TelegramKeyboards.input(),
                    BotScreen.REMINDER_DAY_INPUT, day, null, null);
        } else if (TelegramKeyboards.RESET_DAY_TIME.equals(text)) {
            showReminderDay(userId, chatId, inputId, day,
                    reminders.clearDayTime(userId, DayOfWeek.of(day)));
        } else {
            showReminderDay(userId, chatId, inputId, day, null);
        }
    }

    private void handleReminderDayInput(long userId, long chatId, long inputId, String text,
            BotUiState state) throws Exception {
        int day = state.selectedDay();
        if (TelegramKeyboards.BACK.equals(text)) {
            showReminderDay(userId, chatId, inputId, day, null);
            return;
        }
        String answer = reminders.setDayTime(userId, DayOfWeek.of(day), text);
        if (answer.startsWith("Укажи")) {
            show(userId, chatId, inputId, answer, TelegramKeyboards.input(),
                    BotScreen.REMINDER_DAY_INPUT, day, null, null);
        } else {
            showReminderDay(userId, chatId, inputId, day, answer);
        }
    }

    private void handleReminderBufferInput(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(text)) {
            showReminderSettings(userId, chatId, inputId, null);
            return;
        }
        String answer = reminders.setBuffer(userId, text);
        if (answer.startsWith("Напиши")) {
            show(userId, chatId, inputId, answer, TelegramKeyboards.input(),
                    BotScreen.REMINDER_BUFFER_INPUT, null, null, null);
        } else {
            showReminderSettings(userId, chatId, inputId, answer);
        }
    }

    private void handleReminderEstimateInput(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(text)) {
            showReminderSettings(userId, chatId, inputId, null);
            return;
        }
        String answer = reminders.setEstimate(userId, text);
        if (answer.startsWith("Напиши")) {
            show(userId, chatId, inputId, answer, TelegramKeyboards.input(),
                    BotScreen.REMINDER_ESTIMATE_INPUT, null, null, null);
        } else {
            showReminderSettings(userId, chatId, inputId, answer);
        }
    }

    private void handleReminderLeadInput(long userId, long chatId, long inputId, String text)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(text)) {
            showReminderSettings(userId, chatId, inputId, null);
            return;
        }
        String answer = reminders.setLead(userId, text);
        if (answer.startsWith("Напиши")) {
            show(userId, chatId, inputId, answer, TelegramKeyboards.input(),
                    BotScreen.REMINDER_LEAD_INPUT, null, null, null);
        } else {
            showReminderSettings(userId, chatId, inputId, answer);
        }
    }

    private int parseChoice(String text) {
        int dot = text.indexOf('.');
        if (dot <= 0 || dot > 3) {
            return 0;
        }
        try {
            return Integer.parseInt(text.substring(0, dot));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void showMain(long userId, long chatId, long inputId, String text) throws Exception {
        show(userId, chatId, inputId, text, TelegramKeyboards.main(timetable.canEdit(userId)),
                BotScreen.MAIN, null, null, "📅");
    }

    private void showGroup(long userId, long chatId, long inputId, String prefix)
            throws Exception {
        GroupInfo current = groups.groupForUser(userId).orElse(null);
        List<GroupInfo> archives = current == null ? groups.archivedGroups(userId) : List.of();
        JoinRequest pending = groups.pendingForUser(userId).orElse(null);
        List<List<Map<String, String>>> rows = new ArrayList<>();
        StringBuilder text = new StringBuilder("👥 Группа");
        if (current == null) {
            text.append("\nАктивной группы нет. Твоё личное расписание доступно как раньше.");
            if (pending != null) {
                text.append("\nОжидает решения заявка в «")
                        .append(pending.groupName()).append("».");
            }
            rows.add(groupRow("Создать группу", "grp:create"));
            if (!archives.isEmpty()) rows.add(groupRow("Архивы (" + archives.size() + ")",
                    "grp:archives:0"));
        } else {
            text.append("\nНазвание: ").append(current.name())
                    .append("\nЧасовой пояс расписания: ").append(current.zoneId());
            Role role = groups.members(userId).stream()
                    .filter(member -> member.userId() == userId)
                    .map(Member::role).findFirst().orElse(Role.MEMBER);
            text.append("\nТвоя роль: ").append(roleName(role));
            rows.add(groupRow("Участники", "grp:members:" + current.id() + ":0"));
            if (role == Role.OWNER) {
                rows.add(groupRow("Ссылка приглашения", "grp:link:" + current.id()));
                rows.add(groupRow("Заявки", "grp:requests:" + current.id() + ":0"));
                rows.add(groupRow("Название и часовой пояс",
                        "grp:owner_settings:" + current.id()));
                rows.add(groupRow("Архивировать группу", "grp:archive:" + current.id()));
            } else {
                rows.add(groupRow("Выйти из группы", "grp:leave:" + current.id()));
            }
            boolean notices = groups.members(userId).stream()
                    .filter(member -> member.userId() == userId)
                    .findFirst().map(Member::changeNotifications).orElse(true);
            rows.add(groupRow("Правки расписания: " + (notices ? "вкл" : "выкл"),
                    "grp:notify:" + current.id()));
        }
        text.append("\nТвой часовой пояс: ").append(groups.userZone(userId));
        rows.add(groupRow("Изменить мой часовой пояс", "grp:user_zone"));
        rows.add(groupRow("🏠 Меню", "menu"));
        show(userId, chatId, inputId, prefix == null ? text.toString()
                        : prefix + "\n\n" + text,
                groupKeyboard(rows), BotScreen.GROUP, null, null, null);
    }

    private static Map<String, Object> groupKeyboard(List<List<Map<String, String>>> rows) {
        return Map.of("inline_keyboard", rows);
    }

    private static List<Map<String, String>> groupRow(String label, String data) {
        return List.of(Map.of("text", label, "callback_data", data));
    }

    private static String roleName(Role role) {
        return switch (role) {
            case OWNER -> "староста";
            case EDITOR -> "редактор";
            case MEMBER -> "участник";
        };
    }

    private void handleGroupName(long userId, long chatId, long inputId, String name,
            BotUiState state)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(name)) {
            showGroup(userId, chatId, inputId, null);
            return;
        }
        if (state.pendingDeleteId() != null && groups.groupForUser(userId)
                .map(group -> group.id() != state.pendingDeleteId()).orElse(true)) {
            showGroup(userId, chatId, inputId, "Группа изменилась. Открой настройки заново.");
            return;
        }
        try {
            if (state.pendingDeleteId() != null) {
                requireCurrentGroup(userId, state.pendingDeleteId());
                groups.rename(userId, name);
                showGroup(userId, chatId, inputId, "Название изменено.");
            } else {
                groups.createGroup(userId, name, MOSCOW);
                showGroup(userId, chatId, inputId, "Группа создана. Отправь приглашение одногруппникам.");
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            show(userId, chatId, inputId, e.getMessage() + "\nНапиши другое название.",
                    TelegramKeyboards.input(), BotScreen.GROUP_NAME_INPUT,
                    null, state.pendingDeleteId(), null);
        }
    }

    private void handleGroupZone(long userId, long chatId, long inputId, String input,
            BotUiState state)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(input)) {
            showGroup(userId, chatId, inputId, null);
            return;
        }
        if (state.pendingDeleteId() == null || groups.groupForUser(userId)
                .map(group -> group.id() != state.pendingDeleteId()).orElse(true)) {
            showGroup(userId, chatId, inputId, "Группа изменилась. Открой настройки заново.");
            return;
        }
        try {
            requireCurrentGroup(userId, state.pendingDeleteId());
            groups.setGroupZone(userId, ZoneId.of(input));
            showGroup(userId, chatId, inputId, "Часовой пояс группы изменён.");
        } catch (DateTimeException | IllegalStateException e) {
            show(userId, chatId, inputId, "Укажи IANA-пояс, например Europe/Moscow.",
                    TelegramKeyboards.input(), BotScreen.GROUP_ZONE_INPUT,
                    null, state.pendingDeleteId(), null);
        }
    }

    private void handleUserZone(long userId, long chatId, long inputId, String input)
            throws Exception {
        if (TelegramKeyboards.BACK.equals(input)) {
            showGroup(userId, chatId, inputId, null);
            return;
        }
        try {
            groups.setUserZone(userId, ZoneId.of(input));
            showGroup(userId, chatId, inputId, "Твой часовой пояс изменён.");
        } catch (DateTimeException | IllegalStateException e) {
            show(userId, chatId, inputId, "Укажи IANA-пояс, например Europe/Moscow.",
                    TelegramKeyboards.input(), BotScreen.USER_ZONE_INPUT,
                    null, null, null);
        }
    }

    private void showDaySelect(long userId, long chatId, long inputId) throws Exception {
        show(userId, chatId, inputId, "Выбери день недели для просмотра:",
                TelegramKeyboards.days(), BotScreen.DAY_SELECT, null, null, null);
    }

    private void showAddDay(long userId, long chatId, long inputId) throws Exception {
        show(userId, chatId, inputId, "В какой день добавить пару?",
                TelegramKeyboards.days(), BotScreen.ADD_DAY, null, null, null);
    }

    private void showDay(long userId, long chatId, long inputId, int day, String prefix)
            throws Exception {
        String text = timetable.describeTemplateDay(userId, DayOfWeek.of(day))
                + localDayTimes(userId, DayOfWeek.of(day));
        show(userId, chatId, inputId, prefix == null ? text : prefix + "\n\n" + text,
                TelegramKeyboards.dayView(timetable.canEdit(userId)), BotScreen.DAY_VIEW,
                day, null, null);
    }

    private String localDayTimes(long userId, DayOfWeek day) {
        ZoneId groupZone = timetable.scheduleZone(userId);
        ZoneId userZone = timetable.userZone(userId);
        if (groupZone.equals(userZone)) return "";
        List<Lesson> lessons = timetable.lessonsForDay(userId, day);
        if (lessons.isEmpty()) return "";
        LocalDate next = LocalDate.now(groupZone)
                .with(TemporalAdjusters.nextOrSame(day));
        StringBuilder result = new StringBuilder("\n\n🕒 По твоему времени на ближайший ")
                .append(dayName(day)).append(":");
        for (Lesson lesson : lessons) {
            ZonedDateTime start = next.atTime(lesson.startTime()).atZone(groupZone)
                    .withZoneSameInstant(userZone);
            ZonedDateTime end = next.atTime(lesson.endTime()).atZone(groupZone)
                    .withZoneSameInstant(userZone);
            result.append("\n").append(lesson.subject()).append(": ")
                    .append(start.format(CLOCK)).append("–").append(end.format(CLOCK));
            if (!start.toLocalDate().equals(next)) {
                result.append(" (").append(start.toLocalDate()).append(")");
            }
        }
        return result.toString();
    }

    private String dayName(DayOfWeek day) {
        return switch (day) {
            case MONDAY -> "понедельник";
            case TUESDAY -> "вторник";
            case WEDNESDAY -> "среду";
            case THURSDAY -> "четверг";
            case FRIDAY -> "пятницу";
            case SATURDAY -> "субботу";
            case SUNDAY -> "воскресенье";
        };
    }

    private void beginLesson(long userId, long chatId, long inputId, int day, WeekType week)
            throws Exception {
        timetable.beginLessonEntry(userId, DayOfWeek.of(day), week);
        show(userId, chatId, inputId, LESSON_PROMPT,
                TelegramKeyboards.input(), BotScreen.LESSON_INPUT, day, null, null);
    }

    private void showDeleteList(long userId, long chatId, long inputId, int day)
            throws Exception {
        List<Lesson> lessons = timetable.lessonsForDay(userId, DayOfWeek.of(day));
        if (lessons.isEmpty()) {
            showDay(userId, chatId, inputId, day, "В этот день пока нет пар для удаления.");
            return;
        }
        show(userId, chatId, inputId, "Какую пару удалить?",
                TelegramKeyboards.deleteList(lessons), BotScreen.DELETE_LIST, day, null, null);
    }

    private void showSettings(long userId, long chatId, long inputId, String prefix)
            throws Exception {
        boolean common = timetable.isCommonSchedule(userId);
        String text = "⚙️ Настройки\nРежим недель: "
                + (common ? TelegramKeyboards.COMMON : TelegramKeyboards.ODD_EVEN);
        show(userId, chatId, inputId, prefix == null ? text : prefix + "\n\n" + text,
                TelegramKeyboards.settings(common, timetable.canEdit(userId)),
                BotScreen.SETTINGS, null, null,
                "⚙️");
    }

    private void showCommute(long userId, long chatId, long inputId, String prefix)
            throws Exception {
        String text = commute.status(userId);
        show(userId, chatId, inputId, prefix == null ? text : prefix + "\n\n" + text,
                TelegramKeyboards.commute(commute.isActive(userId)), BotScreen.COMMUTE,
                null, null, null);
    }

    private void showReminderSettings(long userId, long chatId, long inputId, String prefix)
            throws Exception {
        String text = reminders.settingsText(userId);
        show(userId, chatId, inputId, prefix == null ? text : prefix + "\n\n" + text,
                TelegramKeyboards.reminders(), BotScreen.REMINDER_SETTINGS,
                null, null, null);
    }

    private void showReminderDaySelect(long userId, long chatId, long inputId)
            throws Exception {
        show(userId, chatId, inputId, "Для какого дня задать время сообщения?",
                TelegramKeyboards.reminderDays(), BotScreen.REMINDER_DAY_SELECT,
                null, null, null);
    }

    private void showReminderDay(long userId, long chatId, long inputId, int day, String prefix)
            throws Exception {
        String text = reminders.daySettingsText(userId, DayOfWeek.of(day));
        show(userId, chatId, inputId, prefix == null ? text : prefix + "\n\n" + text,
                TelegramKeyboards.reminderDay(), BotScreen.REMINDER_DAY_VIEW,
                day, null, null);
    }

    private void show(long userId, long chatId, long inputId, String text,
            Map<String, Object> keyboard, BotScreen screen, Integer day, Long pendingDeleteId,
            String emoji) throws Exception {
        if (emoji != null && !text.startsWith(emoji)) {
            text = emoji + " " + text;
        }
        BotUiState previous = uiStates.find(userId);
        // Пользователям старой версии один раз скрываем клавиатуру под полем ввода.
        if (!previous.inlineUi() && previous.screenMessageId() != null) {
            api.sendMessage(chatId, "Кнопки меню теперь находятся под сообщением ниже.",
                    Map.of("remove_keyboard", true));
        }
        long screenId;
        // Нажатие inline-кнопки меняет существующее сообщение без флуда в чате.
        // После обычного текстового ввода создаём новый экран под сообщением пользователя.
        if (inputId == 0 && previous.inlineUi() && previous.screenMessageId() != null) {
            try {
                api.editMessageText(chatId, previous.screenMessageId(), text, keyboard);
                screenId = previous.screenMessageId();
            } catch (Exception e) {
                log.debug("Не удалось изменить экран Telegram, отправляю новый", e);
                screenId = api.sendMessage(chatId, text, keyboard);
            }
        } else {
            screenId = api.sendMessage(chatId, text, keyboard);
        }
        uiStates.save(userId, new BotUiState(screen, day, pendingDeleteId, screenId, true));
        // Старый экран остаётся в истории, но его кнопки больше не работают.
        if (previous.inlineUi() && previous.screenMessageId() != null
                && previous.screenMessageId() != screenId) {
            try {
                api.clearInlineKeyboard(chatId, previous.screenMessageId());
            } catch (Exception e) {
                log.debug("Не удалось убрать кнопки со старого экрана Telegram", e);
            }
        }
    }

    private void handleCallback(JsonNode callback) throws Exception {
        String callbackId = callback.path("id").asString();
        try {
            api.answerCallbackQuery(callbackId);
        } catch (Exception e) {
            log.debug("Не удалось подтвердить старую кнопку", e);
        }
        long userId = callback.path("from").path("id").asLong();
        JsonNode chat = callback.path("message").path("chat");
        if (userId <= 0 || !timetable.hasAccess(userId)
                || !"private".equals(chat.path("type").asString())) {
            return;
        }
        long chatId = chat.path("id").asLong();
        long messageId = callback.path("message").path("message_id").asLong();
        String data = callback.path("data").asString();
        if (data.startsWith("grp:a:") || data.startsWith("grp:r:")) {
            handleRequestDecision(userId, chatId, messageId, data);
            return;
        }
        if (data.startsWith("morning_start:")) {
            if (!data.substring("morning_start:".length())
                    .equals(LocalDate.now(timetable.userZone(userId)).toString())) {
                return;
            }
            String answer = commute.start(userId);
            try {
                api.clearInlineKeyboard(chatId, messageId);
            } catch (Exception e) {
                log.debug("Не удалось убрать кнопку из утреннего сообщения", e);
            }
            showCommute(userId, chatId, messageId, answer);
            return;
        }
        BotUiState state = uiStates.find(userId);
        if (!state.inlineUi()) {
            showMain(userId, chatId, 0, "Меню обновлено. Выбери действие кнопками ниже.");
            return;
        }
        // Игнорируем кнопки со старых экранов: их контекст уже мог измениться.
        if (state.screenMessageId() == null || state.screenMessageId() != messageId) {
            return;
        }
        if (data.startsWith("grp:")) {
            handleGroupCallback(userId, chatId, data);
            return;
        }
        if (state.screen() == BotScreen.DELETE_LIST
                && (data.startsWith("delete_lesson:") || data.startsWith("pick:"))) {
            Integer day = state.selectedDay();
            if (day == null || day < 1 || day > 7) {
                showDaySelect(userId, chatId, 0);
                return;
            }
            if (data.startsWith("pick:")) {
                // Старые кнопки содержат позицию, которая могла уже измениться.
                showDeleteList(userId, chatId, 0, day);
                return;
            }
            try {
                long lessonId = Long.parseLong(data.substring("delete_lesson:".length()));
                if (lessonId > 0) {
                    showDeleteChoice(userId, chatId, 0, day, lessonId);
                    return;
                }
            } catch (NumberFormatException e) {
                // Некорректный или устаревший callback обновит текущий список.
            }
            showDeleteList(userId, chatId, 0, day);
            return;
        }
        String text = TelegramKeyboards.callbackText(data);
        if (text != null) {
            handleAction(userId, chatId, 0, text, state);
        }
    }

    private void handleRequestDecision(long userId, long chatId, long messageId, String data)
            throws Exception {
        try {
            long requestId = Long.parseLong(data.substring(6));
            if (data.startsWith("grp:a:")) groups.approve(userId, requestId);
            else groups.reject(userId, requestId);
            try {
                api.clearInlineKeyboard(chatId, messageId);
            } catch (Exception e) {
                log.debug("Не удалось убрать кнопки заявки", e);
            }
            showGroup(userId, chatId, 0, data.startsWith("grp:a:")
                    ? "Заявка принята." : "Заявка отклонена.");
        } catch (IllegalArgumentException | IllegalStateException e) {
            showGroup(userId, chatId, 0,
                    "Заявка уже обработана или у тебя больше нет права принять решение.");
        }
    }

    private void handleGroupCallback(long userId, long chatId, String data) throws Exception {
        try {
            if (data.equals("grp:create")) {
                show(userId, chatId, 0, "Напиши название новой группы.",
                        TelegramKeyboards.input(), BotScreen.GROUP_NAME_INPUT,
                        null, null, null);
            } else if (data.startsWith("grp:rename:")) {
                long groupId = parseGroupId(data, "grp:rename:");
                requireOwnedGroup(userId, groupId);
                show(userId, chatId, 0, "Напиши новое название группы.",
                        TelegramKeyboards.input(), BotScreen.GROUP_NAME_INPUT,
                        null, groupId, null);
            } else if (data.equals("grp:user_zone")) {
                show(userId, chatId, 0,
                        "Напиши часовой пояс из базы IANA, например Europe/Moscow или Asia/Yekaterinburg.",
                        TelegramKeyboards.input(), BotScreen.USER_ZONE_INPUT,
                        null, null, null);
            } else if (data.startsWith("grp:group_zone:")) {
                long groupId = parseGroupId(data, "grp:group_zone:");
                requireOwnedGroup(userId, groupId);
                show(userId, chatId, 0,
                        "Напиши часовой пояс группы из базы IANA, например Europe/Moscow.",
                        TelegramKeyboards.input(), BotScreen.GROUP_ZONE_INPUT,
                        null, groupId, null);
            } else if (data.startsWith("grp:owner_settings:")) {
                long groupId = parseGroupId(data, "grp:owner_settings:");
                requireOwnedGroup(userId, groupId);
                show(userId, chatId, 0, "Настройки группы", groupKeyboard(List.of(
                        groupRow("Переименовать", "grp:rename:" + groupId),
                        groupRow("Пояс расписания", "grp:group_zone:" + groupId),
                        groupRow("Новая ссылка", "grp:rotate:" + groupId),
                        groupRow("⬅️ Назад", "grp:back"))),
                        BotScreen.GROUP, null, null, null);
            } else if (data.startsWith("grp:link:")) {
                GroupInfo group = requireOwnedGroup(userId, parseGroupId(data, "grp:link:"));
                showGroup(userId, chatId, 0, "Приглашение: https://t.me/"
                        + api.botUsername() + "?start=g_" + group.inviteToken());
            } else if (data.startsWith("grp:rotate:")) {
                long groupId = parseGroupId(data, "grp:rotate:");
                requireOwnedGroup(userId, groupId);
                String username = api.botUsername();
                requireOwnedGroup(userId, groupId);
                GroupInfo group = groups.rotateInvite(userId);
                showGroup(userId, chatId, 0, "Новая ссылка: https://t.me/"
                        + username + "?start=g_" + group.inviteToken());
            } else if (data.startsWith("grp:notify:")) {
                requireCurrentGroup(userId, parseGroupId(data, "grp:notify:"));
                boolean enabled = groups.members(userId).stream()
                        .filter(member -> member.userId() == userId)
                        .findFirst().map(Member::changeNotifications).orElse(true);
                groups.setChangeNotifications(userId, !enabled);
                showGroup(userId, chatId, 0, "Уведомления о правках "
                        + (!enabled ? "включены." : "выключены."));
            } else if (data.startsWith("grp:leave:")) {
                long groupId = parseGroupId(data, "grp:leave:");
                requireCurrentGroup(userId, groupId);
                confirmGroupAction(userId, chatId,
                        "Выйти из группы? Для повторного вступления понадобится новая заявка.",
                        "grp:do_leave:" + groupId);
            } else if (data.startsWith("grp:do_leave:")) {
                requireCurrentGroup(userId, parseGroupId(data, "grp:do_leave:"));
                groups.leave(userId);
                showGroup(userId, chatId, 0, "Ты вышел из группы. Личное расписание снова активно.");
            } else if (data.startsWith("grp:archive:")) {
                long groupId = parseGroupId(data, "grp:archive:");
                requireOwnedGroup(userId, groupId);
                confirmGroupAction(userId, chatId,
                        "Архивировать группу? Участники вернутся к личным расписаниям, ссылка перестанет работать.",
                        "grp:do_archive:" + groupId);
            } else if (data.startsWith("grp:do_archive:")) {
                requireOwnedGroup(userId, parseGroupId(data, "grp:do_archive:"));
                groups.archive(userId);
                showGroup(userId, chatId, 0, "Группа в архиве. Участники вернулись к личным расписаниям.");
            } else if (data.startsWith("grp:restore:")) {
                groups.restore(userId, Long.parseLong(data.substring("grp:restore:".length())));
                showGroup(userId, chatId, 0, "Группа восстановлена. Старая ссылка больше не действует.");
            } else if (data.startsWith("grp:archives:")) {
                showArchives(userId, chatId, parsePositiveOffset(data, "grp:archives:"));
            } else if (data.startsWith("grp:members:")) {
                long[] selection = parseGroupSelection(data, "grp:members:");
                requireCurrentGroup(userId, selection[0]);
                showMembers(userId, chatId, pageOffset(selection[1]));
            } else if (data.startsWith("grp:requests:")) {
                long[] selection = parseGroupSelection(data, "grp:requests:");
                requireOwnedGroup(userId, selection[0]);
                showRequests(userId, chatId, pageOffset(selection[1]));
            } else if (data.startsWith("grp:kick:") || data.startsWith("grp:transfer:")) {
                String prefix = data.startsWith("grp:kick:") ? "grp:kick:" : "grp:transfer:";
                long[] selection = parseGroupSelection(data, prefix);
                requireOwnedGroup(userId, selection[0]);
                long memberId = selection[1];
                if (memberId <= 0) throw new IllegalArgumentException("Неверный ID участника.");
                List<Member> members = groups.members(userId);
                Member member = members.stream()
                        .filter(candidate -> candidate.userId() == memberId && memberId != userId)
                        .findFirst().orElseThrow(() -> new IllegalArgumentException("Участник не найден."));
                Map<String, Long> names = memberNameCounts(members);
                String name = GroupDisplayNames.label(member.displayName(), memberId,
                        names.get(GroupDisplayNames.key(member.displayName(), memberId)) > 1);
                String action = data.startsWith("grp:kick:")
                        ? "Исключить участника «" : "Передать группу участнику «";
                String target = data.startsWith("grp:kick:")
                        ? "grp:do_kick:" : "grp:do_transfer:";
                confirmGroupAction(userId, chatId,
                        action + name + "»?",
                        target + selection[0] + ":" + memberId);
            } else if (data.startsWith("grp:edit:") || data.startsWith("grp:view:")
                    || data.startsWith("grp:do_kick:") || data.startsWith("grp:do_transfer:")) {
                String prefix = data.substring(0, data.indexOf(':', 4) + 1);
                long[] selection = parseGroupSelection(data, prefix);
                requireOwnedGroup(userId, selection[0]);
                long memberId = selection[1];
                if (memberId <= 0) throw new IllegalArgumentException("Неверный ID участника.");
                if (data.startsWith("grp:edit:")) groups.setRole(userId, memberId, Role.EDITOR);
                else if (data.startsWith("grp:view:")) groups.setRole(userId, memberId, Role.MEMBER);
                else if (data.startsWith("grp:do_kick:")) groups.kick(userId, memberId);
                else groups.transfer(userId, memberId);
                showMembers(userId, chatId, 0);
            } else {
                showGroup(userId, chatId, 0, null);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            showGroup(userId, chatId, 0,
                    "Действие устарело или недоступно. Обнови экран и попробуй снова.");
        }
    }

    private void confirmGroupAction(long userId, long chatId, String prompt, String callback)
            throws Exception {
        show(userId, chatId, 0, prompt, groupKeyboard(List.of(
                groupRow("Да, выполнить", callback),
                groupRow("Нет, назад", "grp:back"))),
                BotScreen.GROUP, null, null, null);
    }

    private int parsePositiveOffset(String data, String prefix) {
        int offset = Integer.parseInt(data.substring(prefix.length()));
        return Math.max(0, offset);
    }

    private long parseGroupId(String data, String prefix) {
        long groupId = Long.parseLong(data.substring(prefix.length()));
        if (groupId <= 0) throw new IllegalArgumentException("Неверный ID группы.");
        return groupId;
    }

    private long[] parseGroupSelection(String data, String prefix) {
        String[] parts = data.substring(prefix.length()).split(":", -1);
        if (parts.length != 2) throw new IllegalArgumentException("Неверная кнопка группы.");
        long groupId = Long.parseLong(parts[0]);
        long selection = Long.parseLong(parts[1]);
        if (groupId <= 0 || selection < 0) {
            throw new IllegalArgumentException("Неверная кнопка группы.");
        }
        return new long[] {groupId, selection};
    }

    private int pageOffset(long selection) {
        if (selection > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Неверная страница списка.");
        }
        return (int) selection;
    }

    private GroupInfo requireCurrentGroup(long userId, Long groupId) {
        if (groupId == null) throw new IllegalStateException("Группа изменилась.");
        GroupInfo group = groups.groupForUser(userId).orElseThrow();
        if (group.id() != groupId) throw new IllegalStateException("Группа изменилась.");
        return group;
    }

    private GroupInfo requireOwnedGroup(long userId, long groupId) {
        GroupInfo group = requireCurrentGroup(userId, groupId);
        if (group.ownerUserId() != userId) {
            throw new IllegalStateException("Доступно только старосте.");
        }
        return group;
    }

    private void showArchives(long userId, long chatId, int offset) throws Exception {
        List<GroupInfo> archives = groups.archivedGroups(userId);
        int from = Math.min(offset, archives.size());
        int to = Math.min(from + 10, archives.size());
        List<List<Map<String, String>>> rows = new ArrayList<>();
        StringBuilder text = new StringBuilder("Архивные группы:");
        for (GroupInfo group : archives.subList(from, to)) {
            text.append("\n").append(group.name());
            String label = group.name().length() > 38
                    ? group.name().substring(0, 37) + "…" : group.name();
            rows.add(groupRow("Восстановить «" + label + "»",
                    "grp:restore:" + group.id()));
        }
        if (to < archives.size()) rows.add(groupRow("Далее →", "grp:archives:" + to));
        if (from > 0) rows.add(groupRow("← Назад", "grp:archives:" + Math.max(0, from - 10)));
        rows.add(groupRow("👥 Группа", "grp:back"));
        show(userId, chatId, 0, text.toString(), groupKeyboard(rows),
                BotScreen.GROUP, null, null, null);
    }

    private void showRequests(long userId, long chatId, int offset) throws Exception {
        GroupInfo group = groups.groupForUser(userId).orElseThrow();
        if (group.ownerUserId() != userId) throw new IllegalStateException();
        List<JoinRequest> requests = groups.pendingRequests(userId);
        Map<String, Long> names = requestNameCounts(requests);
        int from = Math.min(offset, requests.size());
        int to = Math.min(from + 10, requests.size());
        StringBuilder text = new StringBuilder("Ожидают решения: ").append(requests.size());
        List<List<Map<String, String>>> rows = new ArrayList<>();
        for (JoinRequest request : requests.subList(from, to)) {
            String name = GroupDisplayNames.label(request.displayName(), request.userId(),
                    names.get(GroupDisplayNames.key(request.displayName(), request.userId())) > 1);
            text.append("\n").append(name);
            rows.add(List.of(Map.of("text", "✅ " + name,
                            "callback_data", "grp:a:" + request.id()),
                    Map.of("text", "❌ " + name,
                            "callback_data", "grp:r:" + request.id())));
        }
        if (to < requests.size()) rows.add(groupRow("Далее →",
                "grp:requests:" + group.id() + ":" + to));
        if (from > 0) rows.add(groupRow("← Назад",
                "grp:requests:" + group.id() + ":" + Math.max(0, from - 10)));
        rows.add(groupRow("👥 Группа", "grp:back"));
        show(userId, chatId, 0, text.toString(), groupKeyboard(rows),
                BotScreen.GROUP_REQUESTS, null, null, null);
    }

    private void showMembers(long userId, long chatId, int offset) throws Exception {
        List<Member> members = groups.members(userId);
        Map<String, Long> names = memberNameCounts(members);
        GroupInfo group = groups.groupForUser(userId).orElseThrow();
        int from = Math.min(offset, members.size());
        int to = Math.min(from + 8, members.size());
        StringBuilder text = new StringBuilder("Участники: ").append(members.size());
        List<List<Map<String, String>>> rows = new ArrayList<>();
        for (Member member : members.subList(from, to)) {
            String name = GroupDisplayNames.label(member.displayName(), member.userId(),
                    names.get(GroupDisplayNames.key(member.displayName(), member.userId())) > 1);
            text.append("\n").append(name)
                    .append(" — ").append(roleName(member.role()));
            if (group.ownerUserId() == userId && member.userId() != userId) {
                rows.add(List.of(Map.of("text", member.role() == Role.EDITOR
                                ? "Читатель " + name : "Редактор " + name,
                                "callback_data", (member.role() == Role.EDITOR
                                        ? "grp:view:" : "grp:edit:")
                                        + group.id() + ":" + member.userId()),
                        Map.of("text", "Исключить " + name,
                                "callback_data", "grp:kick:" + group.id()
                                        + ":" + member.userId())));
                rows.add(groupRow("Передать старосту → " + name,
                        "grp:transfer:" + group.id() + ":" + member.userId()));
            }
        }
        if (to < members.size()) rows.add(groupRow("Далее →",
                "grp:members:" + group.id() + ":" + to));
        if (from > 0) rows.add(groupRow("← Назад",
                "grp:members:" + group.id() + ":" + Math.max(0, from - 8)));
        rows.add(groupRow("👥 Группа", "grp:back"));
        show(userId, chatId, 0, text.toString(), groupKeyboard(rows),
                BotScreen.GROUP_MEMBERS, null, null, null);
    }

    private Map<String, Long> memberNameCounts(List<Member> members) {
        return members.stream().collect(Collectors.groupingBy(
                member -> GroupDisplayNames.key(member.displayName(), member.userId()),
                Collectors.counting()));
    }

    private Map<String, Long> requestNameCounts(List<JoinRequest> requests) {
        return requests.stream().collect(Collectors.groupingBy(
                request -> GroupDisplayNames.key(request.displayName(), request.userId()),
                Collectors.counting()));
    }
}
