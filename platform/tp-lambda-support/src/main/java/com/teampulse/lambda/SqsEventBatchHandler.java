package com.teampulse.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.events.codec.InboundEvent;
import com.teampulse.events.codec.MalformedEventException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Template for SQS-triggered Lambdas (ADR-018): decodes each message of the batch into an
 * {@link InboundEvent}, processes it, and reports <em>partial batch failures</em> so only failed
 * messages are retried (event source mapping uses {@code ReportBatchItemFailures}).
 *
 * <p>Subclasses implement {@link #process(InboundEvent)} for the detail-types they declare in
 * {@link #handledTypes()}; other types are acknowledged without work.
 */
public abstract class SqsEventBatchHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private static final Logger log = LoggerFactory.getLogger(SqsEventBatchHandler.class);

    protected final EventCodec codec;

    protected SqsEventBatchHandler(EventCodec codec) {
        this.codec = codec;
    }

    /** Detail-types this function processes, e.g. {@code ActivityCompleted.v1}. */
    protected abstract Set<String> handledTypes();

    /**
     * Processes one event. Must be idempotent: it is called again for redelivered messages.
     *
     * @throws RuntimeException to have this message (only) retried
     */
    protected abstract void process(InboundEvent event);

    @Override
    public SQSBatchResponse handleRequest(SQSEvent batch, Context context) {
        List<SQSBatchResponse.BatchItemFailure> failures = new ArrayList<>();
        for (SQSEvent.SQSMessage message : batch.getRecords()) {
            if (!processMessage(message)) {
                failures.add(SQSBatchResponse.BatchItemFailure.builder()
                        .withItemIdentifier(message.getMessageId())
                        .build());
            }
        }
        if (!failures.isEmpty()) {
            log.warn("{} of {} messages failed and will be retried", failures.size(), batch.getRecords().size());
        }
        return SQSBatchResponse.builder().withBatchItemFailures(failures).build();
    }

    /** @return {@code true} if the message is done (processed or intentionally skipped) */
    private boolean processMessage(SQSEvent.SQSMessage message) {
        MDC.put("sqsMessageId", message.getMessageId());
        try {
            InboundEvent event = codec.decodeEventBridgeMessage(message.getBody());
            if (!handledTypes().contains(event.detailType())) {
                return true;
            }
            MDC.put("eventId", event.envelope().eventId().toString());
            MDC.put("eventType", event.detailType());
            process(event);
            return true;
        } catch (MalformedEventException ex) {
            // Retried and eventually dead-lettered so an operator can inspect it; never log the body.
            log.error("Malformed message {}: {}", message.getMessageId(), ex.getMessage());
            return false;
        } catch (RuntimeException ex) {
            log.error("Processing failed for message {}", message.getMessageId(), ex);
            return false;
        } finally {
            MDC.remove("sqsMessageId");
            MDC.remove("eventId");
            MDC.remove("eventType");
        }
    }
}
