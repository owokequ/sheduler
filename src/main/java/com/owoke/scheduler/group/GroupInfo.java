package com.owoke.scheduler.group;

import java.time.ZoneId;

public record GroupInfo(long id, String name, long ownerUserId, long scheduleId,
                        ZoneId zoneId, String inviteToken, boolean archived) { }
