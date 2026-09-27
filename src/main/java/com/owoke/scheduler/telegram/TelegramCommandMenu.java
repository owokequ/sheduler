package com.owoke.scheduler.telegram;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Регистрирует команды и системную кнопку Menu при запуске бота. */
@Component
@ConditionalOnProperty(prefix = "scheduler.telegram", name = "polling-enabled",
        havingValue = "true", matchIfMissing = true)
public class TelegramCommandMenu {
    private static final Logger log = LoggerFactory.getLogger(TelegramCommandMenu.class);
    private static final List<Map<String, String>> COMMANDS = List.of(
            command("start", "Создать расписание или открыть бот"),
            command("menu", "Главное меню"),
            command("today", "Пары сегодня и время выхода"),
            command("schedule", "Расписание по дням"),
            command("group", "Группа, приглашения и участники"),
            command("add", "Добавить пару"),
            command("trip", "Записать дорогу в вуз"),
            command("settings", "Настройки расписания и напоминаний"),
            command("setsemester", "Указать начало семестра"),
            command("setweek", "Как считается чётность недель"),
            command("help", "Подсказка по командам"),
            command("cancel", "Отменить ввод и открыть меню"));

    private final TelegramApiClient api;
    private volatile boolean registered;

    public TelegramCommandMenu(TelegramApiClient api) {
        this.api = api;
    }

    @Scheduled(initialDelay = 1_000, fixedDelay = 300_000)
    public void registerIfNeeded() {
        if (registered) {
            return;
        }
        try {
            api.setMyCommands(COMMANDS);
            api.setCommandsMenuButton();
            registered = true;
            log.info("Команды Telegram и кнопка Menu зарегистрированы");
        } catch (Exception e) {
            // После временного сбоя сети повторим попытку, не останавливая бота.
            log.warn("Не удалось настроить кнопку Menu; повторю через пять минут", e);
        }
    }

    private static Map<String, String> command(String name, String description) {
        return Map.of("command", name, "description", description);
    }
}
