package com.teampulse.events.codec;

import com.teampulse.events.EventEnvelope;
import tools.jackson.databind.JsonNode;

/**
 * An event as received from an SQS queue fed by EventBridge (or by the local router, which
 * produces the same shape). The payload stays a JSON tree until a handler converts it to its record.
 *
 * @param detailType EventBridge detail-type, e.g. {@code ActivityCompleted.v1}
 * @param source     EventBridge source, e.g. {@code teampulse.tracking}
 * @param envelope   TeamPulse envelope with untyped {@code data}
 */
public record InboundEvent(String detailType, String source, EventEnvelope<JsonNode> envelope) {
}
