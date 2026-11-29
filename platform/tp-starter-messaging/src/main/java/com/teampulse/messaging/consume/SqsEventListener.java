package com.teampulse.messaging.consume;

import com.teampulse.events.codec.MalformedEventException;
import io.awspring.cloud.sqs.annotation.SqsListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Receives messages from this service's own SQS queue ({@code teampulse.events.queue}, one queue + DLQ
 * per consumer, ADR-015) and hands them to the {@link EventDispatcher}. Messages are acknowledged only
 * when dispatching succeeds (Spring Cloud AWS {@code ON_SUCCESS} acknowledgement).
 */
public class SqsEventListener {

    private static final Logger log = LoggerFactory.getLogger(SqsEventListener.class);

    private final EventDispatcher dispatcher;

    public SqsEventListener(EventDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @SqsListener("${teampulse.events.queue}")
    public void onMessage(String body) {
        try {
            dispatcher.dispatch(body);
        } catch (MalformedEventException ex) {
            // Poison message: rethrow so it reaches the DLQ after maxReceiveCount; log without the body.
            log.error("Malformed event will be retried and dead-lettered: {}", ex.getMessage());
            throw ex;
        }
    }
}
