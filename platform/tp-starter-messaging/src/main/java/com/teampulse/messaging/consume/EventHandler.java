package com.teampulse.messaging.consume;

import com.teampulse.events.EventEnvelope;
import com.teampulse.events.EventTypes;

import java.util.function.Consumer;

/**
 * A consumer of one event type. Services declare handlers as beans; the {@link EventDispatcher} routes
 * each message to every handler registered for its detail-type.
 *
 * <p>Handlers run inside a transaction together with the {@code processed_message} de-duplication
 * insert, with the event's tenant bound. They must be idempotent with respect to business state
 * anyway (e.g. version checks on projections), because ordering across events is not guaranteed.
 *
 * @param <T> payload record type
 */
public interface EventHandler<T> {

    /** EventBridge detail-type handled, e.g. {@code ActivityCompleted.v1}. */
    String detailType();

    /** Payload record the {@code data} field is converted to. */
    Class<T> payloadType();

    /**
     * Applies the event. Throwing makes the message visible again for retry; after
     * {@code maxReceiveCount} (5) receives SQS moves it to the DLQ.
     */
    void handle(EventEnvelope<T> event);

    /** Stable name used as part of the de-duplication key; defaults to the class name. */
    default String handlerName() {
        return getClass().getSimpleName();
    }

    /**
     * Creates a handler for version 1 of {@code eventName}, so each subscription is one readable line:
     * {@code EventHandler.of("habitArchived", EventTypes.HABIT_ARCHIVED, HabitArchived.class, e -> ...)}.
     *
     * @param name stable handler name (part of the de-duplication key; never rename a deployed handler)
     */
    static <T> EventHandler<T> of(String name, String eventName, Class<T> payloadType,
                                  Consumer<EventEnvelope<T>> action) {
        String detailType = EventTypes.detailType(eventName, 1);
        return new EventHandler<>() {
            @Override public String detailType() { return detailType; }
            @Override public Class<T> payloadType() { return payloadType; }
            @Override public String handlerName() { return name; }
            @Override public void handle(EventEnvelope<T> event) { action.accept(event); }
        };
    }
}
