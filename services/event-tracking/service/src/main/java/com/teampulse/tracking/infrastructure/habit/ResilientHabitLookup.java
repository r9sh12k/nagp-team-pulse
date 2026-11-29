package com.teampulse.tracking.infrastructure.habit;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.tracking.application.port.HabitLookup;
import com.teampulse.web.error.ApiExceptions.DependencyUnavailableException;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.web.client.HttpClientErrorException;

import java.util.Optional;
import java.util.UUID;

/**
 * Projection-miss fallback to habit-service behind a Resilience4j circuit breaker + time limiter
 * (ADR-019, Backend.md §9.2). A 404 is a valid answer (the habit does not exist), not a failure, so it
 * is handled <em>inside</em> the protected call and never opens the circuit. Any other failure — or an
 * open circuit — becomes 503 with {@code Retry-After} within the time limit (P3.2 resilience test).
 */
public class ResilientHabitLookup implements HabitLookup {

    static final String CIRCUIT = "habit-service";
    private static final int RETRY_AFTER_SECONDS = 5;

    private final HabitClient client;
    private final CircuitBreaker circuitBreaker;

    public ResilientHabitLookup(HabitClient client, CircuitBreakerFactory<?, ?> circuitBreakers) {
        this.client = client;
        this.circuitBreaker = circuitBreakers.create(CIRCUIT);
    }

    @Override
    public Optional<HabitSnapshot> find(UUID habitId, UUID orgId) {
        return circuitBreaker.run(
                () -> fetch(habitId, orgId),
                failure -> {
                    throw new DependencyUnavailableException(CIRCUIT, RETRY_AFTER_SECONDS, failure);
                });
    }

    private Optional<HabitSnapshot> fetch(UUID habitId, UUID orgId) {
        try {
            return Optional.ofNullable(client.habit(habitId, orgId));
        } catch (HttpClientErrorException.NotFound notFound) {
            return Optional.empty();
        }
    }
}
