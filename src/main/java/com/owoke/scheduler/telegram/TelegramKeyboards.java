package com.owoke.scheduler.telegram;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.owoke.scheduler.timetable.Lesson;

public final class TelegramKeyboards {
    public static final String TODAY = "📅 Сегодня";
    public static final String SCHEDULE = "📆 Расписание";
    public static final String ADD = "➕ Добавить пару";
    public static final String SETTINGS = "⚙️ Настройки";
    public static final String COMMUTE = "🚎 Дорога";
    public static final String START_TRIP = "🚶 Вышел";
    public static final String TROLLEY = "🚎 Приехал троллейбус";
    public static final String METRO = "🚇 Приехал поезд метро";
    public static final String ARRIVED = "🏫 Я в вузе";
    public static final String CANCEL_TRIP = "Отменить поездку";
    public static final String REMINDERS = "⏰ Напоминания";
    public static final String TOGGLE_REMINDER = "🔔 Включить / выключить";
    public static final String REMINDER_DAYS = "🗓 Время по дням";
    public static final String REMINDER_BUFFER = "⏱ Запас до пары";
    public static final String REMINDER_ESTIMATE = "🚪 Время дороги вручную";
    public static final String REMINDER_LEAD = "⏳ За сколько до пары";
    public static final String SET_DAY_TIME = "✏️ Задать время";
    public static final String RESET_DAY_TIME = "↩️ По умолчанию";
    public static final String MENU = "🏠 Меню";
    public static final String BACK = "⬅️ Назад";
    public static final String CANCEL = "❌ Отмена";
    public static final String MODE = "Режим недель";
    public static final String SEMESTER = "Начало семестра";
    public static final String COMMON = "Недели не делятся";
    public static final String ODD_EVEN = "Чётные / нечётные";
    public static final String EVERY_WEEK = "Каждую неделю";
    public static final String ODD_WEEKS = "Нечётные недели";
    public static final String EVEN_WEEKS = "Чётные недели";
    public static final String ADD_HERE = "➕ Добавить в этот день";
    public static final String DELETE = "🗑 Удалить пару";
    public static final String YES_DELETE = "Да, удалить";
    public static final String NO_DELETE = "Нет, оставить";
    public static final String GROUP = "👥 Группа";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String[] DAYS = {
            "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"
    };

    private TelegramKeyboards() {
    }

    public static int dayNumber(String text) {
        for (int i = 0; i < DAYS.length; i++) {
            if (DAYS[i].equals(text)) {
                return i + 1;
            }
        }
        return 0;
    }

    /** Превращаем короткий callback_data обратно в действие понятное обработчику. */
    public static String callbackText(String data) {
        if (data.startsWith("day:")) {
            try {
                int day = Integer.parseInt(data.substring(4));
                return day >= 1 && day <= DAYS.length ? DAYS[day - 1] : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (data.startsWith("pick:")) {
            try {
                int index = Integer.parseInt(data.substring(5));
                return index > 0 ? index + ". " : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return switch (data) {
            case "today" -> TODAY;
            case "schedule" -> SCHEDULE;
            case "add" -> ADD;
            case "settings" -> SETTINGS;
            case "commute" -> COMMUTE;
            case "start_trip" -> START_TRIP;
            case "trolley" -> TROLLEY;
            case "metro" -> METRO;
            case "arrived" -> ARRIVED;
            case "cancel_trip" -> CANCEL_TRIP;
            case "reminders" -> REMINDERS;
            case "toggle_reminder" -> TOGGLE_REMINDER;
            case "reminder_days" -> REMINDER_DAYS;
            case "reminder_buffer" -> REMINDER_BUFFER;
            case "reminder_estimate" -> REMINDER_ESTIMATE;
            case "reminder_lead" -> REMINDER_LEAD;
            case "group" -> GROUP;
            case "set_day_time" -> SET_DAY_TIME;
            case "reset_day_time" -> RESET_DAY_TIME;
            case "menu" -> MENU;
            case "back" -> BACK;
            case "cancel" -> CANCEL;
            case "mode" -> MODE;
            case "semester" -> SEMESTER;
            case "common" -> COMMON;
            case "odd_even" -> ODD_EVEN;
            case "every" -> EVERY_WEEK;
            case "odd" -> ODD_WEEKS;
            case "even" -> EVEN_WEEKS;
            case "add_here" -> ADD_HERE;
            case "delete" -> DELETE;
            case "yes_delete" -> YES_DELETE;
            case "no_delete" -> NO_DELETE;
            default -> null;
        };
    }

    public static Map<String, Object> main() {
        return main(true);
    }

    public static Map<String, Object> main(boolean canEdit) {
        return keyboard(List.of(
                List.of(TODAY, SCHEDULE),
                canEdit ? List.of(ADD, COMMUTE) : List.of(COMMUTE),
                List.of(GROUP, SETTINGS)));
    }

    public static Map<String, Object> days() {
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < DAYS.length; i += 2) {
            rows.add(i + 1 < DAYS.length
                    ? List.of(DAYS[i], DAYS[i + 1])
                    : List.of(DAYS[i]));
        }
        rows.add(List.of(MENU));
        return keyboard(rows);
    }

    public static Map<String, Object> reminderDays() {
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < DAYS.length; i += 2) {
            rows.add(i + 1 < DAYS.length
                    ? List.of(DAYS[i], DAYS[i + 1])
                    : List.of(DAYS[i]));
        }
        rows.add(List.of(BACK, MENU));
        return keyboard(rows);
    }

    public static Map<String, Object> dayView() {
        return dayView(true);
    }

    public static Map<String, Object> dayView(boolean canEdit) {
        if (!canEdit) {
            return keyboard(List.of(List.of(BACK, MENU)));
        }
        return keyboard(List.of(
                List.of(ADD_HERE, DELETE),
                List.of(BACK, MENU)));
    }

    public static Map<String, Object> weeks() {
        return keyboard(List.of(
                List.of(EVERY_WEEK),
                List.of(ODD_WEEKS, EVEN_WEEKS),
                List.of(BACK, MENU)));
    }

    public static Map<String, Object> settings(boolean common) {
        return settings(common, true);
    }

    public static Map<String, Object> settings(boolean common, boolean canEdit) {
        List<List<String>> rows = new ArrayList<>();
        if (canEdit) rows.add(List.of(MODE));
        if (!common && canEdit) {
            rows.add(List.of(SEMESTER));
        }
        rows.add(List.of(REMINDERS));
        rows.add(List.of(MENU));
        return keyboard(rows);
    }

    public static Map<String, Object> commute(boolean active) {
        return active
                ? keyboard(List.of(
                        List.of(TROLLEY, METRO),
                        List.of(ARRIVED),
                        List.of(CANCEL_TRIP),
                        List.of(MENU)))
                : keyboard(List.of(List.of(START_TRIP), List.of(MENU)));
    }

    public static Map<String, Object> morningTrip(LocalDate date) {
        return Map.of("inline_keyboard", List.of(List.of(Map.of(
                "text", START_TRIP,
                "callback_data", "morning_start:" + date))));
    }

    public static Map<String, Object> reminders() {
        return keyboard(List.of(
                List.of(TOGGLE_REMINDER),
                List.of(REMINDER_DAYS),
                List.of(REMINDER_BUFFER, REMINDER_ESTIMATE),
                List.of(REMINDER_LEAD),
                List.of(BACK, MENU)));
    }

    public static Map<String, Object> reminderDay() {
        return keyboard(List.of(
                List.of(SET_DAY_TIME, RESET_DAY_TIME),
                List.of(BACK, MENU)));
    }

    public static Map<String, Object> modes() {
        return keyboard(List.of(
                List.of(COMMON),
                List.of(ODD_EVEN),
                List.of(BACK, MENU)));
    }

    public static Map<String, Object> deleteList(List<Lesson> lessons) {
        List<List<Map<String, String>>> rows = new ArrayList<>();
        for (int i = 0; i < lessons.size(); i++) {
            Lesson lesson = lessons.get(i);
            String label = (i + 1) + ". " + lesson.startTime().format(TIME)
                    + " " + lesson.subject();
            if (label.length() > 45) {
                label = label.substring(0, 44) + "…";
            }
            rows.add(List.of(Map.of("text", label,
                    "callback_data", "delete_lesson:" + lesson.id())));
        }
        rows.add(List.of(
                Map.of("text", BACK, "callback_data", callbackData(BACK)),
                Map.of("text", MENU, "callback_data", callbackData(MENU))));
        return Map.of("inline_keyboard", rows);
    }

    public static Map<String, Object> confirmDelete() {
        return keyboard(List.of(
                List.of(YES_DELETE, NO_DELETE),
                List.of(MENU)));
    }

    public static Map<String, Object> input() {
        return keyboard(List.of(List.of(CANCEL, MENU)));
    }

    private static Map<String, Object> keyboard(List<List<String>> rows) {
        List<List<Map<String, String>>> buttons = new ArrayList<>();
        for (List<String> row : rows) {
            List<Map<String, String>> buttonRow = new ArrayList<>();
            for (String label : row) {
                buttonRow.add(Map.of("text", label, "callback_data", callbackData(label)));
            }
            buttons.add(buttonRow);
        }
        return Map.of("inline_keyboard", buttons);
    }

    private static String callbackData(String label) {
        // В callback_data кладём короткий код, а не длинный текст пары: у Telegram есть лимит.
        int day = dayNumber(label);
        if (day > 0) {
            return "day:" + day;
        }
        if (label.matches("\\d+\\. .*")) {
            return "pick:" + label.substring(0, label.indexOf('.'));
        }
        if (label.equals(TODAY)) return "today";
        if (label.equals(SCHEDULE)) return "schedule";
        if (label.equals(ADD)) return "add";
        if (label.equals(SETTINGS)) return "settings";
        if (label.equals(COMMUTE)) return "commute";
        if (label.equals(START_TRIP)) return "start_trip";
        if (label.equals(TROLLEY)) return "trolley";
        if (label.equals(METRO)) return "metro";
        if (label.equals(ARRIVED)) return "arrived";
        if (label.equals(CANCEL_TRIP)) return "cancel_trip";
        if (label.equals(REMINDERS)) return "reminders";
        if (label.equals(TOGGLE_REMINDER)) return "toggle_reminder";
        if (label.equals(REMINDER_DAYS)) return "reminder_days";
        if (label.equals(REMINDER_BUFFER)) return "reminder_buffer";
        if (label.equals(REMINDER_ESTIMATE)) return "reminder_estimate";
        if (label.equals(REMINDER_LEAD)) return "reminder_lead";
        if (label.equals(GROUP)) return "group";
        if (label.equals(SET_DAY_TIME)) return "set_day_time";
        if (label.equals(RESET_DAY_TIME)) return "reset_day_time";
        if (label.equals(MENU)) return "menu";
        if (label.equals(BACK)) return "back";
        if (label.equals(CANCEL)) return "cancel";
        if (label.equals(MODE)) return "mode";
        if (label.equals(SEMESTER)) return "semester";
        if (label.equals(COMMON)) return "common";
        if (label.equals(ODD_EVEN)) return "odd_even";
        if (label.equals(EVERY_WEEK)) return "every";
        if (label.equals(ODD_WEEKS)) return "odd";
        if (label.equals(EVEN_WEEKS)) return "even";
        if (label.equals(ADD_HERE)) return "add_here";
        if (label.equals(DELETE)) return "delete";
        if (label.equals(YES_DELETE)) return "yes_delete";
        if (label.equals(NO_DELETE)) return "no_delete";
        throw new IllegalArgumentException("Неизвестная кнопка: " + label);
    }
}
