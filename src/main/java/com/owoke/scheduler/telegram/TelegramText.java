package com.owoke.scheduler.telegram;

/** Общая граница для экранов и фоновых сообщений; не разрывает UTF-16 пары. */
final class TelegramText {
    private TelegramText() {
    }

    static String limit(String text) {
        if (text.length() <= 4000) {
            return text;
        }
        int end = 3970;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "\n… Показаны не все пары.";
    }
}
