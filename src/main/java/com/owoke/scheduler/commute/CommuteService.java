package com.owoke.scheduler.commute;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.owoke.scheduler.group.GroupService;

@Service
public class CommuteService {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private final CommuteRepository repository;
    private final GroupService groups;

    public CommuteService(CommuteRepository repository, GroupService groups) {
        this.repository = repository;
        this.groups = groups;
    }

    public String status(long userId) {
        Optional<CommuteTrip> active = repository.active(userId);
        if (active.isPresent()) {
            CommuteTrip trip = active.get();
            StringBuilder text = new StringBuilder("🚶 Поездка началась в ")
                    .append(format(userId, trip.departedAt())).append('.');
            if (trip.trolleyAt() != null) {
                text.append("\n🚎 Троллейбус: ").append(format(userId, trip.trolleyAt()));
            }
            if (trip.metroAt() != null) {
                text.append("\n🚇 Метро: ").append(format(userId, trip.metroAt()));
            }
            return text.toString();
        }
        List<Long> durations = repository.recentDurations(userId);
        return durations.isEmpty()
                ? "🚎 Дорога в вуз\n\nЗапиши первую поездку, чтобы бот узнал время в пути."
                : "🚎 Дорога в вуз\n\nПоездок в расчёте: " + durations.size()
                        + ". Расчётное время в пути: " + estimateFrom(durations).minutes() + " мин.";
    }

    public boolean isActive(long userId) {
        return repository.active(userId).isPresent();
    }

    @Transactional
    public String start(long userId) {
        Instant now = Instant.now();
        Optional<CommuteTrip> active = repository.active(userId);
        if (active.isPresent()) {
            if (Duration.between(active.get().departedAt(), now).toHours() < 6) {
                return "Поездка уже идёт с " + format(userId, active.get().departedAt()) + ".";
            }
            // Если забыли завершить поездку, старую незавершённую запись можно заменить.
            repository.abandon(active.get().id(), userId);
        }
        repository.start(userId, now);
        return "🚶 Записал выход в " + format(userId, now) + ". Отмечай этапы дороги кнопками.";
    }

    @Transactional
    public String markTrolley(long userId) {
        return mark(userId, "trolley_at", "🚎 Троллейбус приехал");
    }

    @Transactional
    public String markMetro(long userId) {
        return mark(userId, "metro_at", "🚇 Поезд метро приехал");
    }

    private String mark(long userId, String column, String label) {
        Optional<CommuteTrip> trip = repository.active(userId);
        if (trip.isEmpty()) {
            return "Сначала нажми «🚶 Вышел» в разделе «Дорога».";
        }
        Instant now = Instant.now();
        if (!repository.mark(userId, trip.get().id(), column, now)) {
            return "Этот этап поездки уже отмечен.";
        }
        return label + " в " + format(userId, now) + ".";
    }

    @Transactional
    public String arrive(long userId) {
        Optional<CommuteTrip> trip = repository.active(userId);
        if (trip.isEmpty()) {
            return "Активной поездки нет. Начни её кнопкой «🚶 Вышел».";
        }
        Instant now = Instant.now();
        long seconds = Duration.between(trip.get().departedAt(), now).getSeconds();
        repository.finish(userId, trip.get().id(), now, seconds);
        long minutes = (seconds + 59) / 60;
        return "🏫 Ты в вузе в " + format(userId, now) + ". Дорога заняла " + minutes + " мин."
                + (seconds < 300 || seconds > 14400
                        ? " Эта поездка вне диапазона 5–240 минут и не войдёт в расчёт."
                        : " Учту её в следующих подсказках.");
    }

    @Transactional
    public String cancel(long userId) {
        Optional<CommuteTrip> trip = repository.active(userId);
        if (trip.isEmpty()) {
            return "Активной поездки нет.";
        }
        repository.abandon(trip.get().id(), userId);
        return "Поездка отменена.";
    }

    public Optional<TravelEstimate> estimate(long userId, Integer manualMinutes) {
        // Реальные поездки имеют приоритет перед введённой вручную оценкой.
        List<Long> durations = repository.recentDurations(userId);
        if (!durations.isEmpty()) {
            return Optional.of(estimateFrom(durations));
        }
        return manualMinutes == null ? Optional.empty()
                : Optional.of(new TravelEstimate(manualMinutes, 0, false));
    }

    private TravelEstimate estimateFrom(List<Long> durations) {
        // Берём 80-й процентиль последних 20 поездок: типичная задержка не приведёт
        // к опозданию. Пока поездок меньше пяти, добавляем ещё 5 минут запаса.
        List<Long> sorted = durations.stream().sorted().toList();
        int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.8) - 1);
        int minutes = (int) ((sorted.get(index) + 59) / 60);
        if (sorted.size() < 5) {
            minutes += 5;
        }
        return new TravelEstimate(minutes, sorted.size(), true);
    }

    private String format(long userId, Instant instant) {
        return TIME.format(instant.atZone(groups.userZone(userId)));
    }
}
