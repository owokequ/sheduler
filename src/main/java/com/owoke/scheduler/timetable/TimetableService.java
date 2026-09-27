package com.owoke.scheduler.timetable;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.owoke.scheduler.group.GroupService;

@Service
public class TimetableService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final TimetableRepository repository;
    private final LessonDraftRepository drafts;
    private final WeekResolver weekResolver;
    private final GroupService groups;

    public TimetableService(TimetableRepository repository, LessonDraftRepository drafts,
            WeekResolver weekResolver, GroupService groups) {
        this.repository = repository;
        this.drafts = drafts;
        this.weekResolver = weekResolver;
        this.groups = groups;
    }

    public long activeScheduleId(long userId) {
        return repository.findOwnerId(userId).orElseThrow(() -> new IllegalArgumentException("Пользователь не зарегистрирован."));
    }

    public ZoneId scheduleZone(long userId) {
        return repository.findScheduleZone(activeScheduleId(userId));
    }

    public ZoneId userZone(long userId) {
        return repository.findUserZone(userId);
    }

    public boolean canEdit(long userId) {
        return repository.canEdit(userId);
    }

    public boolean hasAccess(long userId) {
        // Доступ может вести к собственному расписанию или к расписанию одногруппника.
        return repository.findOwnerId(userId).isPresent();
    }

    public boolean isCommonSchedule(long userId) {
        return repository.findOwnerId(userId)
                .map(ownerId -> repository.findWeekMode(ownerId) == WeekMode.COMMON)
                .orElse(false);
    }

    @Transactional
    public String setWeekMode(long userId, WeekMode mode) {
        var ownerId = repository.findOwnerId(userId);
        if (ownerId.isEmpty() || !canEdit(userId)) {
            return "Режим расписания может менять только староста или редактор.";
        }
        if (mode == WeekMode.COMMON && repository.hasVariableLessons(ownerId.get())) {
            return "Пока нельзя включить общее расписание: в нём есть пары с чётностью "
                    + "или ограничением по номерам недель. Сначала убери эти пары.";
        }
        drafts.delete(userId);
        repository.saveWeekMode(ownerId.get(), mode);
        groups.recordChange(userId, "Режим недель в общем расписании изменён.");
        return mode == WeekMode.COMMON
                ? "Готово. Одно расписание действует на все недели без деления на чётные и нечётные."
                : "Готово. Пары можно разделять на чётные и нечётные недели.";
    }

    @Transactional
    public boolean registerIfNeeded(long userId, String firstName, LocalDate today) {
        if (repository.findOwnerId(userId).isPresent()) {
            return false;
        }
        String name = firstName == null ? "" : firstName.trim();
        if (name.isBlank()) {
            name = "Пользователь " + userId;
        }
        if (name.length() > 80) {
            name = name.substring(0, 80);
        }
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        repository.registerOwner(userId, name, monday);
        return true;
    }

    @Transactional
    public String setSemesterStart(long userId, String dateText) {
        var ownerId = repository.findOwnerId(userId);
        if (ownerId.isEmpty() || !canEdit(userId)) {
            return "Изменить начало семестра может только староста или редактор.";
        }
        LocalDate monday;
        try {
            monday = LocalDate.parse(dateText);
        } catch (DateTimeParseException e) {
            return "Дата должна быть в формате ГГГГ-ММ-ДД.";
        }
        if (monday.getDayOfWeek() != DayOfWeek.MONDAY) {
            return "Укажи дату понедельника первой недели.";
        }
        repository.saveSemesterStart(ownerId.get(), monday);
        groups.recordChange(userId, "Начало семестра в общем расписании изменено на " + monday.format(DATE) + ".");
        return "Первая неделя семестра начинается " + monday.format(DATE) + ".";
    }

    public String describeDay(long userId, LocalDate date) {
        var ownerId = repository.findOwnerId(userId);
        if (ownerId.isEmpty()) {
            return "У тебя пока нет доступа к этому расписанию.";
        }
        if (repository.findWeekMode(ownerId.get()) == WeekMode.COMMON) {
            return formatDay(dayName(date.getDayOfWeek()) + " — моё расписание на "
                    + date.format(DATE),
                    lessonsForDate(userId, date), userId, date);
        }
        LocalDate semesterMonday = repository.findSemesterStart(ownerId.get());
        long semesterWeek = weekResolver.semesterWeek(date, semesterMonday);
        if (semesterWeek < 1 || semesterWeek > 18) {
            return "На " + date.format(DATE) + " семестровое расписание не задано.";
        }
        WeekType week = weekResolver.resolve(date, semesterMonday);
        List<Lesson> lessons = lessonsForDate(userId, date);

        return formatDay(dayName(date.getDayOfWeek()) + " — моё расписание на "
                + date.format(DATE) + "\nНеделя " + semesterWeek + " · "
                + (week == WeekType.ODD ? "нечётная" : "чётная"), lessons, userId, date);
    }

    public List<Lesson> lessonsForDate(long userId, LocalDate date) {
        // Сначала находим владельца расписания, затем применяем режим и чётность недели.
        var ownerId = repository.findOwnerId(userId);
        if (ownerId.isEmpty()) {
            return List.of();
        }
        if (repository.findWeekMode(ownerId.get()) == WeekMode.COMMON) {
            return repository.findCommonLessons(ownerId.get(), date.getDayOfWeek());
        }
        LocalDate semesterMonday = repository.findSemesterStart(ownerId.get());
        long semesterWeek = weekResolver.semesterWeek(date, semesterMonday);
        if (semesterWeek < 1 || semesterWeek > 18) {
            return List.of();
        }
        return repository.findLessons(ownerId.get(), date.getDayOfWeek(),
                weekResolver.resolve(date, semesterMonday), semesterWeek);
    }

    private String formatDay(String header, List<Lesson> lessons, long userId, LocalDate date) {
        StringBuilder answer = new StringBuilder(header);
        if (lessons.isEmpty()) {
            return answer.append("\n\nПар нет.").toString();
        }
        for (Lesson lesson : lessons) {
            appendLesson(answer, lesson);
            ZoneId groupZone = scheduleZone(userId);
            ZoneId localZone = userZone(userId);
            if (!groupZone.equals(localZone)) {
                ZonedDateTime start = resolveGroupTime(date.atTime(lesson.startTime()), groupZone)
                        .withZoneSameInstant(localZone);
                ZonedDateTime end = resolveGroupTime(date.atTime(lesson.endTime()), groupZone)
                        .withZoneSameInstant(localZone);
                answer.append("\n   Местное время: ")
                        .append(start.format(DATE)).append(' ')
                        .append(start.format(TIME)).append("–").append(end.format(TIME));
                if (!start.toLocalDate().equals(end.toLocalDate()))
                    answer.append(" (").append(end.format(DATE)).append(')');
            }
        }
        return answer.toString();
    }

    private ZonedDateTime resolveGroupTime(LocalDateTime local, ZoneId zone) {
        var rules = zone.getRules();
        var offsets = rules.getValidOffsets(local);
        if (offsets.isEmpty()) {
            // A skipped wall-clock time means the first real minute after the gap.
            return rules.getTransition(local).getDateTimeAfter().atZone(zone);
        }
        // When clocks repeat, use the earlier occurrence.
        return ZonedDateTime.ofLocal(local, zone, offsets.getFirst());
    }

    public String describeTemplateDay(long userId, DayOfWeek day) {
        var ownerId = repository.findOwnerId(userId);
        if (ownerId.isEmpty()) {
            return "У тебя пока нет доступа к этому расписанию.";
        }
        List<Lesson> lessons = repository.findAllForDay(ownerId.get(), day);
        boolean common = repository.findWeekMode(ownerId.get()) == WeekMode.COMMON;
        StringBuilder answer = new StringBuilder("📅 ").append(dayName(day))
                .append(" — моё расписание");
        if (lessons.isEmpty()) {
            return answer.append("\n\nПар пока нет.").toString();
        }

        for (Lesson lesson : lessons) {
            appendLesson(answer, lesson);
            if (!common) {
                StringBuilder weeks = new StringBuilder();
                if (lesson.firstWeek() != 1 || lesson.lastWeek() != 18) {
                    weeks.append("недели ").append(lesson.firstWeek())
                            .append("–").append(lesson.lastWeek());
                }
                WeekType type = lesson.weekType();
                WeekParity parity = lesson.parity();
                String parityText = type == WeekType.ODD || parity == WeekParity.ODD
                        ? "нечётные" : type == WeekType.EVEN || parity == WeekParity.EVEN
                                ? "чётные" : null;
                if (parityText != null) {
                    if (!weeks.isEmpty()) {
                        weeks.append(" · ");
                    }
                    weeks.append(parityText);
                }
                if (!weeks.isEmpty()) {
                    answer.append("\n   🗓 ").append(weeks);
                }
            }
        }
        ZoneId groupZone = scheduleZone(userId);
        if (!groupZone.equals(userZone(userId))) {
            answer.append("\n\nВремя здесь указано по часовому поясу расписания (")
                    .append(groupZone)
                    .append("). Местное время для конкретной даты смотри в «Сегодня».");
        }
        return answer.toString();
    }

    private void appendLesson(StringBuilder answer, Lesson lesson) {
        // Единый формат пары для экрана «Сегодня» и просмотра дня недели.
        answer.append("\n\n")
                .append(lessonIcon(lesson.subject()))
                .append(" ")
                .append(lesson.startTime().format(TIME))
                .append("–")
                .append(lesson.endTime().format(TIME))
                .append(" — ")
                .append(lesson.subject());
        if (lesson.room() != null && !lesson.room().isBlank()) {
            answer.append(" · Кабинет ").append(lesson.room());
        }
    }

    private String lessonIcon(String subject) {
        String normalized = subject.toLowerCase(Locale.ROOT);
        if (normalized.contains("лабораторная")) {
            return "🧪";
        }
        if (normalized.contains("лекция")) {
            return "📘";
        }
        if (normalized.contains("практика")) {
            return "📝";
        }
        if (subject.equalsIgnoreCase("Физкультура")) {
            return "🏃";
        }
        return "📚";
    }

    public List<Lesson> lessonsForDay(long userId, DayOfWeek day) {
        return repository.findOwnerId(userId)
                .map(ownerId -> repository.findAllForDay(ownerId, day))
                .orElseGet(List::of);
    }

    public Optional<Lesson> findLesson(long userId, long id) {
        return repository.findOwnerId(userId)
                .flatMap(ownerId -> repository.findById(ownerId, id));
    }

    @Transactional
    public boolean deleteLesson(long userId, long id) {
        if (!canEdit(userId)) return false;
        boolean deleted = repository.findOwnerId(userId)
                .map(ownerId -> repository.deleteLesson(ownerId, id)).orElse(false);
        if (deleted) groups.recordChange(userId, "Пара удалена из общего расписания.");
        return deleted;
    }

    public void beginLessonEntry(long userId, DayOfWeek day, WeekType weekType) {
        if (!canEdit(userId)) return;
        repository.findOwnerId(userId).ifPresent(ownerId -> drafts.save(userId,
                new LessonDraft(day, repository.findWeekMode(ownerId) == WeekMode.COMMON
                        ? WeekType.EVERY : weekType)));
    }

    public boolean hasPendingLesson(long userId) {
        return drafts.findByUserId(userId).isPresent();
    }

    @Transactional
    public String completeLessonEntry(long userId, String input) {
        var ownerId = repository.findOwnerId(userId);
        if (ownerId.isEmpty()) {
            drafts.delete(userId);
            return "У тебя пока нет доступа к этому расписанию.";
        }
        if (!canEdit(userId)) {
            drafts.delete(userId);
            return "Изменять расписание может только староста или редактор.";
        }
        Optional<LessonDraft> draft = drafts.findByUserId(userId);
        if (draft.isEmpty()) {
            return "Начни добавление пары через /schedule.";
        }

        String hint = "Формат: 09:00 10:30 Название предмета | аудитория";
        String[] parts = input.split("\\|", 2);
        String[] fields = parts[0].trim().split("\\s+", 3);
        if (fields.length != 3 || !fields[0].matches("\\d{2}:\\d{2}")
                || !fields[1].matches("\\d{2}:\\d{2}")) {
            return hint;
        }

        LocalTime start;
        LocalTime end;
        try {
            start = LocalTime.parse(fields[0]);
            end = LocalTime.parse(fields[1]);
        } catch (DateTimeParseException e) {
            return hint;
        }
        if (!start.isBefore(end)) {
            return "Время окончания должно быть позже начала.";
        }

        String subject = fields[2].trim();
        String room = parts.length == 2 ? parts[1].trim() : null;
        if (subject.isBlank() || subject.length() > 120 || (room != null && room.length() > 80)) {
            return "Название или аудитория слишком длинные. " + hint;
        }
        if (room != null && room.isBlank()) {
            room = null;
        }

        LessonDraft selected = draft.get();
        WeekType selectedWeek = repository.findWeekMode(ownerId.get()) == WeekMode.COMMON
                ? WeekType.EVERY : selected.weekType();
        repository.insertLesson(ownerId.get(), selected.dayOfWeek(), selectedWeek, start,
                end, subject, room);
        groups.recordChange(userId, "В общее расписание добавлена пара: "
                + dayName(selected.dayOfWeek()) + ", " + start.format(TIME) + " — " + subject + ".");
        drafts.delete(userId);
        return "Пара добавлена в расписание: " + dayName(selected.dayOfWeek())
                + ", " + start.format(TIME) + "–" + end.format(TIME) + " — " + subject
                + " [" + weekName(selectedWeek) + "].";
    }

    public void cancelLessonEntry(long userId) {
        drafts.delete(userId);
    }

    private String weekName(WeekType weekType) {
        return switch (weekType) {
            case EVERY -> "каждую неделю";
            case ODD -> "нечётные недели";
            case EVEN -> "чётные недели";
        };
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
