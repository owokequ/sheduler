package com.owoke.scheduler.telegram;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TelegramTextTests {
    @Test
    void keepsShortMessagesAndBoundsLongSchedules() {
        assertEquals("Расписание 📅", TelegramText.limit("Расписание 📅"));
        assertEquals(4000, TelegramText.limit("a".repeat(4000)).length());
        String result = TelegramText.limit("a".repeat(5000));
        assertTrue(result.length() <= 4000);
        assertTrue(result.endsWith("Показаны не все пары."));
    }

    @Test
    void doesNotSplitEmojiAtTruncationBoundary() {
        String result = TelegramText.limit("a".repeat(3969) + "📅" + "b".repeat(100));
        assertEquals('\n', result.charAt(3969));
        assertFalse(result.chars().anyMatch(c -> Character.isSurrogate((char) c)));
    }
}
