package com.owoke.scheduler.telegram;

import java.net.URI;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "scheduler.telegram")
public record TelegramProperties(String token, String proxyUrl) {
    public TelegramProperties {
        if (token == null || token.isBlank()
                || "put-your-bot-token-here".equals(token)) {
            throw new IllegalArgumentException(
                    "Не задан SCHEDULER_BOT_TOKEN — токен Telegram-бота");
        }

        proxyUrl = proxyUrl == null ? "" : proxyUrl.trim();
        if (!proxyUrl.isEmpty()) {
            URI uri;
            try {
                uri = URI.create(proxyUrl);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Некорректный SCHEDULER_TELEGRAM_PROXY_URL", e);
            }
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || (!uri.getPath().isEmpty() && !"/".equals(uri.getPath()))) {
                throw new IllegalArgumentException(
                        "SCHEDULER_TELEGRAM_PROXY_URL должен быть HTTPS-адресом Worker без пути и параметров");
            }
            proxyUrl = proxyUrl.replaceAll("/+$", "");
        }
    }

    public boolean useProxy() {
        return !proxyUrl.isEmpty();
    }
}
