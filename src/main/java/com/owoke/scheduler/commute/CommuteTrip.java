package com.owoke.scheduler.commute;

import java.time.Instant;

/** Отметки одной поездки; промежуточные этапы могут быть пропущены. */
public record CommuteTrip(long id, Instant departedAt, Instant trolleyAt,
        Instant metroAt, Instant arrivedAt) {
}
