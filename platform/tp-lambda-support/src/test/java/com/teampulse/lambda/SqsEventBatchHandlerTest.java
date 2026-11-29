package com.teampulse.lambda;

import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.teampulse.events.EventEnvelope;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.events.codec.InboundEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SqsEventBatchHandlerTest {

    private final EventCodec codec = new EventCodec(EventCodec.defaultMapper());

    @Test
    void reportsOnlyFailedMessagesAsBatchItemFailures() {
        List<UUID> processed = new ArrayList<>();
        UUID poisonEmployee = UUID.randomUUID();
        SqsEventBatchHandler handler = new SqsEventBatchHandler(codec) {
            @Override protected Set<String> handledTypes() { return Set.of("EmployeeOffboarded.v1"); }
            @Override protected void process(InboundEvent event) {
                UUID employee = codec.payload(event, EmployeeOffboarded.class).employeeId();
                if (employee.equals(poisonEmployee)) {
                    throw new IllegalStateException("simulated failure");
                }
                processed.add(employee);
            }
        };
        UUID ok = UUID.randomUUID();
        SQSEvent batch = batch(message("m1", offboarded(ok)), message("m2", offboarded(poisonEmployee)),
                message("m3", "garbage"));

        SQSBatchResponse response = handler.handleRequest(batch, null);

        assertThat(processed).containsExactly(ok);
        assertThat(response.getBatchItemFailures())
                .extracting(SQSBatchResponse.BatchItemFailure::getItemIdentifier)
                .containsExactly("m2", "m3");
    }

    private String offboarded(UUID employeeId) {
        EventEnvelope<EmployeeOffboarded> envelope = new EventEnvelope<>(UUID.randomUUID(), "EmployeeOffboarded", 1,
                Instant.now(), UUID.randomUUID(), "test", null, new EmployeeOffboarded(employeeId));
        return codec.eventBridgeMessage("teampulse.identity", envelope);
    }

    private static SQSEvent.SQSMessage message(String id, String body) {
        SQSEvent.SQSMessage message = new SQSEvent.SQSMessage();
        message.setMessageId(id);
        message.setBody(body);
        return message;
    }

    private static SQSEvent batch(SQSEvent.SQSMessage... messages) {
        SQSEvent event = new SQSEvent();
        event.setRecords(List.of(messages));
        return event;
    }
}
