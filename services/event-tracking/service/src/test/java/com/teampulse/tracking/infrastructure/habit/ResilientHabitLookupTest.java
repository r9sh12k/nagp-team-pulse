package com.teampulse.tracking.infrastructure.habit;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.web.error.ApiExceptions.DependencyUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.cloud.client.circuitbreaker.ConfigBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The fallback distinguishes "habit does not exist" (404 → empty) from "habit-service is down" (503). */
class ResilientHabitLookupTest {

    private final UUID habitId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();

    @Test
    void notFoundIsAnAnswerNotAFailure() {
        HabitClient client = (id, org) -> {
            throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "Not Found", null, null, null);
        };

        assertThat(new ResilientHabitLookup(client, new PassThroughCircuitBreakers()).find(habitId, orgId)).isEmpty();
    }

    @Test
    void unavailabilityBecomes503WithRetryAfter() {
        HabitClient client = (id, org) -> {
            throw new ResourceAccessException("connection refused");
        };

        assertThatThrownBy(() -> new ResilientHabitLookup(client, new PassThroughCircuitBreakers()).find(habitId, orgId))
                .isInstanceOfSatisfying(DependencyUnavailableException.class,
                        ex -> assertThat(ex.retryAfterSeconds()).isPositive());
    }

    @Test
    void returnsTheSnapshotWhenAvailable() {
        HabitSnapshot snapshot = new HabitSnapshot(habitId, UUID.randomUUID(), "STEPS", "STEPS",
                java.math.BigDecimal.TEN, "DAILY", null, "UTC", "ACTIVE", 1);
        HabitClient client = (id, org) -> snapshot;

        assertThat(new ResilientHabitLookup(client, new PassThroughCircuitBreakers()).find(habitId, orgId)).contains(snapshot);
    }

    /** Runs the call directly and routes exceptions to the fallback, like a closed circuit. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static final class PassThroughCircuitBreakers extends CircuitBreakerFactory {
        @Override
        public CircuitBreaker create(String id) {
            return new CircuitBreaker() {
                @Override
                public <T> T run(Supplier<T> toRun, Function<Throwable, T> fallback) {
                    try {
                        return toRun.get();
                    } catch (RuntimeException ex) {
                        return fallback.apply(ex);
                    }
                }
            };
        }

        @Override
        protected ConfigBuilder configBuilder(String id) {
            return null;
        }

        @Override
        public void configureDefault(Function defaultConfiguration) {
            // not needed for the test
        }
    }
}
