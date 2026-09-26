package com.owoke.scheduler.telegram;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "scheduler.telegram")
public record TelegramProperties(String token) {
    public TelegramProperties {
        if (token == null || token.isBlank()
                || "put-your-bot-token-here".equals(token)) {
            throw new IllegalArgumentException(
                    "Не задан SCHEDULER_BOT_TOKEN — токен Telegram-бота");
        }
    }
}
