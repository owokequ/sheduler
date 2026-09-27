package com.owoke.scheduler.commute;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.owoke.scheduler.group.GroupService;

class CommuteServiceTests {
    @Test
    void activeTripUsesPersonalTimeZone() {
        CommuteRepository repository = mock(CommuteRepository.class);
        GroupService groups = mock(GroupService.class);
        when(groups.userZone(7)).thenReturn(ZoneId.of("Europe/Berlin"));
        when(repository.active(7)).thenReturn(Optional.of(new CommuteTrip(1,
                Instant.parse("2026-01-01T10:00:00Z"), null, null, null)));

        assertTrue(new CommuteService(repository, groups).status(7).contains("11:00"));
    }
}
