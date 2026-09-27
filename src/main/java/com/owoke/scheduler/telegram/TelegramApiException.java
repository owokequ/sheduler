package com.owoke.scheduler.telegram;

/** Ошибка Bot API с кодом, позволяющим отличить отказ доставки от сбоя сети. */
public class TelegramApiException extends IllegalStateException {
    private final int errorCode;

    public TelegramApiException(String method, int errorCode, String description) {
        super("Telegram " + method + ": " + errorCode + " — " + description);
        this.errorCode = errorCode;
    }

    public int errorCode() {
        return errorCode;
    }
}
