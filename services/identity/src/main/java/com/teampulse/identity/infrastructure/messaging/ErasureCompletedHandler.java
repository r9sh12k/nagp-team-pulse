package com.teampulse.identity.infrastructure.messaging;

import com.teampulse.events.EventEnvelope;
import com.teampulse.events.EventTypes;
import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.identity.application.erasure.ErasureTracker;
import com.teampulse.messaging.consume.EventHandler;
import org.springframework.stereotype.Component;

/** Records each service's {@code ErasureCompleted} confirmation in the erasure tracker (ADR-030). */
@Component
public class ErasureCompletedHandler implements EventHandler<ErasureCompleted> {

    private final ErasureTracker tracker;

    public ErasureCompletedHandler(ErasureTracker tracker) {
        this.tracker = tracker;
    }

    @Override
    public String detailType() {
        return EventTypes.detailType(EventTypes.ERASURE_COMPLETED, 1);
    }

    @Override
    public Class<ErasureCompleted> payloadType() {
        return ErasureCompleted.class;
    }

    @Override
    public void handle(EventEnvelope<ErasureCompleted> event) {
        tracker.confirm(event.data().employeeId(), event.data().service());
    }
}
