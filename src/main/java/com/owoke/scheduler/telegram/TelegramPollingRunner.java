package com.owoke.scheduler.telegram;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

/** Загружает события из Telegram и сохраняет позицию чтения в SQLite. */
@Component
@ConditionalOnProperty(prefix = "scheduler.telegram", name = "polling-enabled",
        havingValue = "true", matchIfMissing = true)
public class TelegramPollingRunner {
    private static final Logger log = LoggerFactory.getLogger(TelegramPollingRunner.class);

    private final BotStateRepository botState;
    private final TelegramApiClient api;
    private final TelegramUpdateHandler handler;
    private Instant retryAfter = Instant.EPOCH;

    public TelegramPollingRunner(TelegramApiClient api, BotStateRepository botState,
            TelegramUpdateHandler handler) {
        this.api = api;
        this.botState = botState;
        this.handler = handler;
    }

    /** Offset сохраняется после каждого события, поэтому рестарт не теряет позицию. */
    @Scheduled(initialDelay = 1_000, fixedDelay = 2_000)
    public void poll() {
        if (Instant.now().isBefore(retryAfter)) {
            return;
        }
        try {
            long offset = botState.readOffset();
            JsonNode updates = api.getUpdates(offset);
            for (JsonNode update : updates) {
                long updateId = update.path("update_id").asLong();
                try {
                    handler.handle(update);
                } catch (TelegramApiException e) {
                    if (e.errorCode() != 403) {
                        throw e;
                    }
                    // Получатель заблокировал бота: повтор не поможет и задержит всех.
                    log.warn("Пропускаю update {}: Telegram запретил доставку ответа", updateId);
                }
                offset = updateId + 1;
                botState.saveOffset(offset);
            }
            retryAfter = Instant.EPOCH;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // При ошибке сети или токена не засыпаем логи каждые две секунды.
            retryAfter = Instant.now().plusSeconds(30);
            log.error("Ошибка при работе с Telegram", e);
        }
    }
}
