package com.owoke.scheduler.reminder;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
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

    public long activeScheduleId(long userId) {
        return timetable.activeScheduleId(userId);
    }

    public ZoneId scheduleZone(long userId) {
        return timetable.scheduleZone(userId);
    }

    public ZoneId userZone(long userId) {
        return timetable.userZone(userId);
    }

    public String today(long userId, LocalDate date) {
        String schedule = timetable.describeDay(userId, date);
        List<Lesson> lessons = timetable.lessonsForDate(userId, date);
        if (lessons.isEmpty()) {
            return "📅 " + schedule;
        }
        ZoneId groupZone = timetable.scheduleZone(userId);
        ZoneId userZone = timetable.userZone(userId);
        ReminderSettings choice = settings.get(userId);
        Optional<TravelEstimate> estimate = commute.estimate(userId, choice.estimateMinutes());
        if (estimate.isEmpty()) {
            return "📅 " + schedule + "\n\n🚪 Время выхода пока не рассчитать. "
                    + "Запиши поездку в разделе «Дорога» или укажи примерное время пути "
                    + "в настройках напоминаний.";
        }
        Lesson first = lessons.getFirst();
        // Время выхода = начало первой пары − дорога − желаемый запас до пары.
        ZonedDateTime classStart = resolve(date, first.startTime(), groupZone)
                .withZoneSameInstant(userZone);
        ZonedDateTime arriveBy = classStart.minusMinutes(choice.bufferMinutes());
        ZonedDateTime leave = classStart
                .minusMinutes(estimate.get().minutes() + choice.bufferMinutes());
        String basis = estimate.get().measured()
                ? "по " + estimate.get().tripCount() + " поездкам"
                : "по заданному времени пути";
        String advice = "\n\n🚪 Выходи в " + leave.format(TIME)
                + "\n🏫 Будь в вузе к " + arriveBy.format(TIME)
                + "\nДорога ≈ " + estimate.get().minutes() + " мин " + basis
                + ", запас до пары " + choice.bufferMinutes() + " мин.";
        if (!leave.toLocalDate().equals(classStart.toLocalDate())) {
            advice = "\n\n🚪 Расчётное время выхода — " + leave.format(TIME)
                    + " предыдущего дня. Проверь время первой пары и дорогу.";
        } else if (classStart.toLocalDate().equals(LocalDate.now(userZone))
                && Instant.now().isAfter(leave.toInstant())) {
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
                + "Твой часовой пояс: " + timetable.userZone(userId) + "\n"
                + "Запас до пары: " + value.bufferMinutes() + " мин\n"
                + "Время дороги: " + travel;
    }

    public Optional<LocalTime> sendTime(long userId, LocalDate date) {
        return sendDateTime(userId, date).map(LocalDateTime::toLocalTime);
    }

    /** Дата здесь относится к паре, а время отправки может попасть на предыдущий день. */
    public Optional<LocalDateTime> sendDateTime(long userId, LocalDate date) {
        return sendInstant(userId, date).map(instant ->
                LocalDateTime.ofInstant(instant, timetable.userZone(userId)));
    }

    /** Момент отправки: дата пары относится к поясу расписания, точное время — к поясу человека. */
    public Optional<Instant> sendInstant(long userId, LocalDate date) {
        Optional<Instant> classReminder = sendClassInstant(userId, date);
        return classReminder.isPresent() ? classReminder : sendFreeDayInstant(userId, date);
    }

    /** Для пары date — календарная дата расписания группы. */
    public Optional<Instant> sendClassInstant(long userId, LocalDate date) {
        ZoneId userZone = timetable.userZone(userId);
        List<Lesson> lessons = timetable.lessonsForDate(userId, date);
        if (lessons.isEmpty()) {
            return Optional.empty();
        }
        ZonedDateTime first = resolve(date, lessons.getFirst().startTime(),
                timetable.scheduleZone(userId));
        LocalDate localClassDate = first.withZoneSameInstant(userZone).toLocalDate();
        // Настройка дня относится к местному дню начала первой пары.
        Optional<LocalTime> dayTime = settings.dayTime(userId,
                localClassDate.getDayOfWeek());
        if (dayTime.isPresent()) {
            return dayTime.map(time -> resolve(localClassDate, time, userZone)
                    .toInstant());
        }
        return Optional.of(first.toInstant().minusSeconds(
                settings.get(userId).leadMinutes() * 60L));
    }

    /** Для свободного дня date — местная дата человека; проверяем пары соседних дат группы. */
    public Optional<Instant> sendFreeDayInstant(long userId, LocalDate date) {
        ZoneId userZone = timetable.userZone(userId);
        ZoneId groupZone = timetable.scheduleZone(userId);
        for (LocalDate groupDate = date.minusDays(2);
                !groupDate.isAfter(date.plusDays(2)); groupDate = groupDate.plusDays(1)) {
            for (Lesson lesson : timetable.lessonsForDate(userId, groupDate)) {
                LocalDate localClassDate = resolve(groupDate, lesson.startTime(), groupZone)
                        .withZoneSameInstant(userZone).toLocalDate();
                if (localClassDate.equals(date)) {
                    return Optional.empty();
                }
            }
        }
        return settings.dayTime(userId, date.getDayOfWeek())
                .map(time -> resolve(date, time, userZone).toInstant());
    }

    /** Gap -> first valid local time; overlap -> earlier offset. */
    private ZonedDateTime resolve(LocalDate date, LocalTime time, ZoneId zone) {
        LocalDateTime local = date.atTime(time);
        var rules = zone.getRules();
        var offsets = rules.getValidOffsets(local);
        if (offsets.isEmpty()) {
            var transition = rules.getTransition(local);
            return ZonedDateTime.ofLocal(transition.getDateTimeAfter(), zone,
                    transition.getOffsetAfter());
        }
        return ZonedDateTime.ofLocal(local, zone, offsets.getFirst());
    }

    public String freeDay(long userId, LocalDate localDate) {
        return "📅 " + localDate + " — по твоему времени пар нет.";
    }

    public String daySettingsText(long userId, DayOfWeek day) {
        String time = settings.dayTime(userId, day)
                .map(value -> value.format(TIME) + " по твоему времени ("
                        + timetable.userZone(userId) + ")")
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
        return dayName(day) + ": буду писать в " + time.format(TIME)
                + " по твоему времени (" + timetable.userZone(userId) + ").";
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

    public String setLead(long userId, String input) {
        Integer minutes = parseMinutes(input, 0, 1440);
        if (minutes == null) {
            return "Напиши интервал от 0 до 1440 минут, например 120.";
        }
        settings.setLead(userId, minutes);
        return "Напомню за " + minutes + " мин до первой пары, если точное время дня не задано.";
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
