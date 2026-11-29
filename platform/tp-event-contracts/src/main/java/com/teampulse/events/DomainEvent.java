package com.teampulse.events;

import java.util.UUID;

/**
 * A business event published on {@code teampulse-bus}.
 *
 * <p>Implementations are immutable records carrying the {@code data} part of the envelope
 * (Backend.md §6.1). The EventBridge {@code detail-type} is {@code <eventName>.v<eventVersion>}
 * (ADR-017). Accessors are deliberately not named {@code getX()} so Jackson does not serialize
 * them as payload fields.
 */
public interface DomainEvent {

    /** Event name without version, e.g. {@code ActivityCompleted}. */
    String eventName();

    /** Major schema version; breaking changes publish a new major in parallel. */
    default int eventVersion() {
        return 1;
    }

    /** Identifier of the aggregate the event is about; stored on the outbox row. */
    UUID aggregateId();

    /** EventBridge detail-type, e.g. {@code ActivityCompleted.v1}. */
    default String detailType() {
        return EventTypes.detailType(eventName(), eventVersion());
    }
}
