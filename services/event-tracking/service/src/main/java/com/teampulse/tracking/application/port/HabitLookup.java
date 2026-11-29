package com.teampulse.tracking.application.port;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.web.error.ApiExceptions.DependencyUnavailableException;

import java.util.Optional;
import java.util.UUID;

/**
 * Port to habit-service's internal API, used <em>only</em> on a projection miss (ADR-010). The adapter
 * is protected by a circuit breaker and time limiter (ADR-019).
 */
public interface HabitLookup {

    /**
     * @return the habit snapshot, or empty if habit-service does not know the habit
     * @throws DependencyUnavailableException (503 + Retry-After) if habit-service is unavailable
     */
    Optional<HabitSnapshot> find(UUID habitId, UUID orgId);
}
