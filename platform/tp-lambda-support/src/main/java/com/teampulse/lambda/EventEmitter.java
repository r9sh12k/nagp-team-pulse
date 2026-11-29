package com.teampulse.lambda;

import com.teampulse.events.DomainEvent;
import com.teampulse.events.EventEnvelope;
import com.teampulse.events.codec.EventCodec;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Emits derived events from Lambdas (e.g. {@code StreakUpdated} after {@code ActivityCompleted}).
 *
 * <p><b>Idempotency:</b> derived event ids are <em>deterministic</em> — a name-based UUID of the
 * causing event id and the derived type. If the function's DynamoDB write committed but emission failed,
 * the retry detects the duplicate write, re-emits from stored state with the same ids, and downstream
 * consumers de-duplicate. Nothing is lost and nothing is double counted.
 */
public class EventEmitter {

    private final EventBridgeClient client;
    private final EventCodec codec;
    private final String busName;
    private final String source;
    private final String producer;
    private final Clock clock;

    public EventEmitter(EventBridgeClient client, EventCodec codec, String busName, String source, String producer,
                        Clock clock) {
        this.client = client;
        this.codec = codec;
        this.busName = busName;
        this.source = source;
        this.producer = producer;
        this.clock = clock;
    }

    /** Emits events caused by {@code cause}; does nothing for an empty list. */
    public void emit(EventEnvelope<?> cause, List<? extends DomainEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        List<PutEventsRequestEntry> entries = new ArrayList<>(events.size());
        for (DomainEvent event : events) {
            EventEnvelope<DomainEvent> envelope = new EventEnvelope<>(derivedId(cause.eventId(), event),
                    event.eventName(), event.eventVersion(), clock.instant(), cause.orgId(), producer,
                    cause.traceparent(), event);
            entries.add(PutEventsRequestEntry.builder()
                    .eventBusName(busName)
                    .source(source)
                    .detailType(envelope.detailType())
                    .detail(codec.envelopeJson(envelope))
                    .build());
        }
        // PutEvents accepts at most 10 entries; derived events per cause are far fewer.
        for (int from = 0; from < entries.size(); from += 10) {
            List<PutEventsRequestEntry> chunk = entries.subList(from, Math.min(entries.size(), from + 10));
            PutEventsResponse response = client.putEvents(PutEventsRequest.builder().entries(chunk).build());
            if (response.failedEntryCount() != null && response.failedEntryCount() > 0) {
                throw new IllegalStateException(response.failedEntryCount() + " derived events were rejected by EventBridge");
            }
        }
    }

    /** Deterministic id of a derived event (see class comment). */
    static UUID derivedId(UUID causeId, DomainEvent event) {
        String name = causeId + "|" + event.detailType() + "|" + event.aggregateId();
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }
}
