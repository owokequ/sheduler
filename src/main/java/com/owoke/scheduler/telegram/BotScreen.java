package com.owoke.scheduler.telegram;

/** Экраны меню бота; состояние нужно для обработки следующего нажатия. */
public enum BotScreen {
    MAIN,
    DAY_SELECT,
    DAY_VIEW,
    ADD_DAY,
    ADD_WEEK,
    LESSON_INPUT,
    DELETE_LIST,
    DELETE_CONFIRM,
    SETTINGS,
    MODE_SELECT,
    SEMESTER_INPUT,
    COMMUTE,
    REMINDER_SETTINGS,
    REMINDER_DAY_SELECT,
    REMINDER_DAY_VIEW,
    REMINDER_DAY_INPUT,
    REMINDER_BUFFER_INPUT,
    REMINDER_ESTIMATE_INPUT,
    REMINDER_LEAD_INPUT,
    GROUP,
    GROUP_NAME_INPUT,
    GROUP_ZONE_INPUT,
    USER_ZONE_INPUT,
    GROUP_MEMBERS,
    GROUP_REQUESTS
}
