package com.owoke.scheduler.reminder;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.owoke.scheduler.commute.CommuteService;
import com.owoke.scheduler.commute.TravelEstimate;
import com.owoke.scheduler.timetable.Lesson;
import com.owoke.scheduler.timetable.TimetableService;

@Service
public class MorningReminderService {
    public static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);

    private final ReminderSettingsRepository settings;
    private final CommuteService commute;
    private final TimetableService timetable;

    public MorningReminderService(ReminderSettingsRepository settings, CommuteService commute,
            TimetableService timetable) {
        this.settings = settings;
        this.commute = commute;
        this.timetable = timetable;
    }

    public String today(long userId, LocalDate date) {
        String schedule = timetable.describeDay(userId, date);
        List<Lesson> lessons = timetable.lessonsForDate(userId, date);
        if (lessons.isEmpty()) {
            return "📅 " + schedule;
        }
        ReminderSettings choice = settings.get(userId);
        Optional<TravelEstimate> estimate = commute.estimate(userId, choice.estimateMinutes());
        if (estimate.isEmpty()) {
            return "📅 " + schedule + "\n\n🚪 Время выхода пока не рассчитать. "
                    + "Запиши поездку в разделе «Дорога» или укажи примерное время пути "
                    + "в настройках напоминаний.";
        }
        Lesson first = lessons.getFirst();
        // Время выхода = начало первой пары − дорога − желаемый запас до пары.
        LocalTime arriveBy = first.startTime().minusMinutes(choice.bufferMinutes());
        LocalDateTime leave = date.atTime(first.startTime())
                .minusMinutes(estimate.get().minutes() + choice.bufferMinutes());
        String basis = estimate.get().measured()
                ? "по " + estimate.get().tripCount() + " поездкам"
                : "по заданному времени пути";
        String advice = "\n\n🚪 Выходи в " + leave.format(TIME)
                + "\n🏫 Будь в вузе к " + arriveBy.format(TIME)
                + "\nДорога ≈ " + estimate.get().minutes() + " мин " + basis
                + ", запас до пары " + choice.bufferMinutes() + " мин.";
        if (!leave.toLocalDate().equals(date)) {
            advice = "\n\n🚪 Расчётное время выхода — " + leave.format(TIME)
                    + " предыдущего дня. Проверь время первой пары и дорогу.";
        } else if (date.equals(LocalDate.now(MOSCOW))
                && LocalDateTime.now(MOSCOW).isAfter(leave)) {
            advice += "\n⚠️ Расчётное время уже прошло — выходи как можно скорее.";
        }
        return "📅 " + schedule + advice;
    }

    public String settingsText(long userId) {
        ReminderSettings value = settings.get(userId);
        Optional<TravelEstimate> estimate = commute.estimate(userId, value.estimateMinutes());
        String travel = estimate.map(e -> e.minutes() + " мин"
                + (e.measured() ? " по поездкам" : " вручную"))
                .orElse("неизвестно");
        return "⏰ Утреннее сообщение\n"
                + "Состояние: " + (value.enabled() ? "включено" : "выключено") + "\n"
                + "По умолчанию: за " + value.leadMinutes() + " мин до первой пары\n"
                + "Запас до пары: " + value.bufferMinutes() + " мин\n"
                + "Время дороги: " + travel;
    }

    public Optional<LocalTime> sendTime(long userId, LocalDate date) {
        return sendDateTime(userId, date).map(LocalDateTime::toLocalTime);
    }

    /** Дата здесь относится к паре, а время отправки может попасть на предыдущий день. */
    public Optional<LocalDateTime> sendDateTime(long userId, LocalDate date) {
        // Настройка конкретного дня важнее относительного времени до первой пары.
        Optional<LocalTime> dayTime = settings.dayTime(userId, date.getDayOfWeek());
        if (dayTime.isPresent()) {
            return dayTime.map(date::atTime);
        }
        List<Lesson> lessons = timetable.lessonsForDate(userId, date);
        if (lessons.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(date.atTime(lessons.getFirst().startTime())
                .minusMinutes(settings.get(userId).leadMinutes()));
    }

    public String daySettingsText(long userId, DayOfWeek day) {
        String time = settings.dayTime(userId, day)
                .map(value -> value.format(TIME) + " по Москве")
                .orElse("за " + settings.get(userId).leadMinutes() + " мин до первой пары");
        return "⏰ " + dayName(day) + "\nВремя сообщения: " + time
                + "\n\nНажми «Задать время», чтобы изменить его для этого дня.";
    }

    public String toggle(long userId) {
        boolean enabled = !settings.get(userId).enabled();
        settings.setEnabled(userId, enabled);
        return enabled ? "Утреннее сообщение включено." : "Утреннее сообщение выключено.";
    }

    public String setDayTime(long userId, DayOfWeek day, String input) {
        LocalTime time;
        try {
            time = LocalTime.parse(input, TIME);
        } catch (DateTimeParseException e) {
            return "Укажи время в формате ЧЧ:ММ, например 06:30.";
        }
        settings.setDayTime(userId, day, time);
        return dayName(day) + ": буду писать в " + time.format(TIME) + " по Москве.";
    }

    public String clearDayTime(long userId, DayOfWeek day) {
        settings.clearDayTime(userId, day);
        return dayName(day) + ": снова действует правило за "
                + settings.get(userId).leadMinutes() + " мин до первой пары.";
    }

    public String setBuffer(long userId, String input) {
        Integer minutes = parseMinutes(input, 0, 60);
        if (minutes == null) {
            return "Напиши запас от 0 до 60 минут, например 15.";
        }
        settings.setBuffer(userId, minutes);
        return "Запас до начала пары: " + minutes + " мин.";
    }

    public String setEstimate(long userId, String input) {
        Integer minutes = parseMinutes(input, 5, 240);
        if (minutes == null) {
            return "Напиши примерное время дороги от 5 до 240 минут, например 60.";
        }
        settings.setEstimate(userId, minutes);
        return "Примерное время дороги: " + minutes + " мин. Когда запишешь поездки, "
                + "бот начнёт использовать их вместо этой оценки.";
    }

    private Integer parseMinutes(String input, int minimum, int maximum) {
        try {
            int value = Integer.parseInt(input.trim());
            return value >= minimum && value <= maximum ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String dayName(DayOfWeek day) {
        return switch (day) {
            case MONDAY -> "Понедельник";
            case TUESDAY -> "Вторник";
            case WEDNESDAY -> "Среда";
            case THURSDAY -> "Четверг";
            case FRIDAY -> "Пятница";
            case SATURDAY -> "Суббота";
            case SUNDAY -> "Воскресенье";
        };
    }
}
