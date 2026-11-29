package com.teampulse.messaging.publish;

import java.util.List;
import java.util.UUID;

/**
 * Port through which the outbox relay sends events to the bus. Implementations must report the
 * outcome per entry: a batch may partially succeed ({@code PutEvents} semantics).
 */
public interface EventPublisher {

    /** Publishes up to 10 messages and returns one result per message, in any order. */
    List<PublishResult> publish(List<OutboundMessage> messages);

    /**
     * One outbox row ready for publication.
     *
     * @param id         outbox row id (= event id)
     * @param detailType e.g. {@code ActivityCompleted.v1}
     * @param envelope   the full envelope JSON for the EventBridge {@code detail}
     */
    record OutboundMessage(UUID id, String detailType, String envelope) {
    }

    /**
     * @param id      outbox row id
     * @param success whether the bus accepted the entry
     * @param error   error description when not successful
     */
    record PublishResult(UUID id, boolean success, String error) {

        public static PublishResult ok(UUID id) {
            return new PublishResult(id, true, null);
        }

        public static PublishResult failed(UUID id, String error) {
            return new PublishResult(id, false, error);
        }
    }
}
