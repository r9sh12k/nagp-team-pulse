package com.teampulse.messaging.publish;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequest;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResultEntry;

import java.util.ArrayList;
import java.util.List;

/**
 * Publishes to the custom EventBridge bus (ADR-015). {@code PutEvents} results are positional: entry
 * {@code i} of the response belongs to entry {@code i} of the request.
 *
 * <p>SDK-level retries are left to the AWS SDK; the relay only retries entries that EventBridge
 * explicitly rejected, so retries are never stacked (ADR-019).
 */
public class EventBridgeEventPublisher implements EventPublisher {

    private final EventBridgeClient client;
    private final String busName;
    private final String source;

    public EventBridgeEventPublisher(EventBridgeClient client, String busName, String source) {
        this.client = client;
        this.busName = busName;
        this.source = source;
    }

    @Override
    public List<PublishResult> publish(List<OutboundMessage> messages) {
        List<PutEventsRequestEntry> entries = messages.stream()
                .map(m -> PutEventsRequestEntry.builder()
                        .eventBusName(busName)
                        .source(source)
                        .detailType(m.detailType())
                        .detail(m.envelope())
                        .build())
                .toList();
        try {
            PutEventsResponse response = client.putEvents(PutEventsRequest.builder().entries(entries).build());
            List<PublishResult> results = new ArrayList<>(messages.size());
            for (int i = 0; i < messages.size(); i++) {
                PutEventsResultEntry entry = response.entries().get(i);
                results.add(entry.errorCode() == null
                        ? PublishResult.ok(messages.get(i).id())
                        : PublishResult.failed(messages.get(i).id(), entry.errorCode() + ": " + entry.errorMessage()));
            }
            return results;
        } catch (SdkException ex) {
            // Whole-call failure (network, throttling after SDK retries): every entry stays pending.
            return messages.stream().map(m -> PublishResult.failed(m.id(), ex.getMessage())).toList();
        }
    }
}
