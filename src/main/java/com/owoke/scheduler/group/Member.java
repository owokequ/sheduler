package com.owoke.scheduler.group;

public record Member(long userId, Role role, boolean changeNotifications, String displayName) { }
