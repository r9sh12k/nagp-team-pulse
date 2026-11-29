package com.teampulse.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The envelope carried in the EventBridge {@code detail} field (Backend.md §6.1, ADR-017).
 *
 * @param eventId     UUIDv7; consumers de-duplicate on it (at-least-once delivery)
 * @param type        event name, e.g. {@code ActivityCompleted}
 * @param version     major schema version
 * @param occurredAt  when the business fact happened (UTC)
 * @param orgId       tenant (organization) the event belongs to; {@code null} only for scheduler ticks
 * @param producer    {@code <service>@<version>} of the emitter
 * @param traceparent W3C trace context so asynchronous hops join the same trace
 * @param data        event-specific payload (one of the records in {@code com.teampulse.events.*})
 * @param <T>         payload type
 */
public record EventEnvelope<T>(
        UUID eventId,
        String type,
        int version,
        Instant occurredAt,
        UUID orgId,
        String producer,
        String traceparent,
        T data) {

    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
    }

    /** EventBridge detail-type of this envelope. */
    public String detailType() {
        return EventTypes.detailType(type, version);
    }

    /** Returns a copy of this envelope with a different payload representation. */
    public <R> EventEnvelope<R> withData(R newData) {
        return new EventEnvelope<>(eventId, type, version, occurredAt, orgId, producer, traceparent, newData);
    }
}
