package com.owoke.scheduler.group;

public record JoinRequest(long id, long groupId, String groupName, long userId, String status,
                          String displayName) { }
