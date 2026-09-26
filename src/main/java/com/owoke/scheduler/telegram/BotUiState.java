package com.owoke.scheduler.telegram;

/** Текущий экран и его контекст; состояние переживает перезапуск бота. */
public record BotUiState(
        BotScreen screen,
        Integer selectedDay,
        Long pendingDeleteId,
        Long screenMessageId,
        boolean inlineUi
) {
    public static BotUiState initial() {
        return new BotUiState(BotScreen.MAIN, null, null, null, false);
    }
}
