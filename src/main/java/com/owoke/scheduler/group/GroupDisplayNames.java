package com.owoke.scheduler.group;

import java.util.Locale;

/** Names shown to users; Telegram IDs remain the stable identifiers for actions. */
public final class GroupDisplayNames {
    private GroupDisplayNames() { }

    public static String base(String storedName, long userId) {
        String name = storedName == null ? "" : storedName.strip().replaceAll("(?U)\\s+", " ");
        return name.isEmpty() || name.matches("(?iu)Пользователь [0-9]+")
                ? "Пользователь" : name;
    }

    public static String key(String storedName, long userId) {
        return base(storedName, userId).toLowerCase(Locale.ROOT);
    }

    public static String label(String storedName, long userId, boolean duplicate) {
        String name = base(storedName, userId);
        return duplicate ? name + " (" + userId + ")" : name;
    }
}
