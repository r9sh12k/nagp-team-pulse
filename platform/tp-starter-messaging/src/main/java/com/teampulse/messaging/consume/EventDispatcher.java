package com.teampulse.messaging.consume;

import com.teampulse.events.EventEnvelope;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.events.codec.InboundEvent;
import com.teampulse.persistence.tenant.TenantContext;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Decodes an SQS message and applies it to every {@link EventHandler} registered for its detail-type.
 *
 * <p>Per handler, in one transaction: bind the event's tenant → insert the de-duplication marker →
 * handle. Duplicates are skipped; unknown detail-types are acknowledged and ignored (a queue may be
 * subscribed to more types than this version handles). Any failure propagates so SQS redelivers.
 */
public class EventDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EventDispatcher.class);

    private final EventCodec codec;
    private final ProcessedMessageStore processed;
    private final TransactionTemplate tx;
    private final String consumerName;
    private final Map<String, List<EventHandler<?>>> handlersByType;
    private final MeterRegistry meters;

    public EventDispatcher(EventCodec codec, ProcessedMessageStore processed, TransactionTemplate tx,
                           String consumerName, List<EventHandler<?>> handlers, MeterRegistry meters) {
        this.codec = codec;
        this.processed = processed;
        this.tx = tx;
        this.consumerName = consumerName;
        this.meters = meters;
        this.handlersByType = handlers.stream().collect(Collectors.groupingBy(EventHandler::detailType));
        log.info("Event consumer '{}' handles {}", consumerName, handlersByType.keySet());
    }

    /** Processes one raw SQS message body. */
    public void dispatch(String messageBody) {
        InboundEvent event = codec.decodeEventBridgeMessage(messageBody);
        List<EventHandler<?>> handlers = handlersByType.getOrDefault(event.detailType(), List.of());
        if (handlers.isEmpty()) {
            log.debug("No handler for {}, acknowledging", event.detailType());
            return;
        }
        putTraceContext(event.envelope());
        try {
            for (EventHandler<?> handler : handlers) {
                apply(event, handler);
            }
        } finally {
            MDC.remove("eventId");
            MDC.remove("eventType");
        }
    }

    private <T> void apply(InboundEvent event, EventHandler<T> handler) {
        EventEnvelope<T> typed = event.envelope().withData(codec.payload(event, handler.payloadType()));
        UUID orgId = typed.orgId() != null ? typed.orgId() : TenantContext.SYSTEM;
        String dedupKey = consumerName + ":" + handler.handlerName();

        boolean applied = Boolean.TRUE.equals(TenantContext.callInTenant(orgId, () -> tx.execute(status -> {
            if (!processed.markProcessed(typed.eventId(), dedupKey)) {
                return false;
            }
            handler.handle(typed);
            return true;
        })));

        meters.counter("events_consumed_total", "type", event.detailType(),
                "result", applied ? "applied" : "duplicate").increment();
        if (!applied) {
            log.debug("Duplicate {} {} skipped by {}", event.detailType(), typed.eventId(), handler.handlerName());
        }
    }

    private static void putTraceContext(EventEnvelope<?> envelope) {
        MDC.put("eventId", envelope.eventId().toString());
        MDC.put("eventType", envelope.type());
    }
}
