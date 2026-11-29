package com.teampulse.events.codec;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.teampulse.events.EventEnvelope;
import com.teampulse.events.EventTypes;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Encodes and decodes TeamPulse events (ADR-017). Shared by the Spring messaging starter, the
 * Lambdas and the local event router so the wire format is defined exactly once.
 *
 * <p>Decoding is tolerant of unknown fields (additive changes within a major version must not break
 * consumers) but strict about the envelope's required fields.
 */
public final class EventCodec {

    private final JsonMapper mapper;

    public EventCodec(JsonMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    /** A mapper suitable for events when no application-configured mapper exists (Lambdas, tools). */
    public static JsonMapper defaultMapper() {
        return JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    /** Serializes an envelope for the EventBridge {@code detail} field (and the outbox payload column). */
    public String envelopeJson(EventEnvelope<?> envelope) {
        return mapper.writeValueAsString(envelope);
    }

    /**
     * Builds the JSON EventBridge delivers to an SQS target, used by the local router and tests to
     * reproduce production messages exactly.
     */
    public String eventBridgeMessage(String source, EventEnvelope<?> envelope) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("version", "0");
        message.put("id", UUID.randomUUID().toString());
        message.put("detail-type", envelope.detailType());
        message.put("source", source);
        message.put("time", envelope.occurredAt().toString());
        message.put("detail", envelope);
        return mapper.writeValueAsString(message);
    }

    /**
     * Decodes an SQS message body produced by an EventBridge rule target or a Scheduler target.
     *
     * <p>Scheduler ticks do not carry a UUID event id (their id is the Scheduler execution id), so a
     * deterministic name-based UUID is derived from it: a redelivered tick therefore de-duplicates.
     *
     * @throws MalformedEventException if the body is not a valid TeamPulse event
     */
    public InboundEvent decodeEventBridgeMessage(String body) {
        RawMessage raw;
        try {
            raw = mapper.readValue(body, RawMessage.class);
        } catch (JacksonException ex) {
            throw new MalformedEventException("Message body is not valid event JSON", ex);
        }
        if (raw.detailType() == null || raw.detail() == null) {
            throw new MalformedEventException("Message lacks detail-type or detail");
        }
        RawDetail d = raw.detail();
        if (d.eventId() == null || d.occurredAt() == null) {
            throw new MalformedEventException("Envelope lacks eventId or occurredAt (" + raw.detailType() + ")");
        }
        String type = d.type() != null ? d.type() : EventTypes.eventNameOf(raw.detailType());
        int version = d.version() != null && d.version() > 0 ? d.version() : 1;
        EventEnvelope<JsonNode> envelope = new EventEnvelope<>(toEventId(raw.detailType(), d.eventId()), type, version,
                d.occurredAt(), d.orgId(), d.producer(), d.traceparent(), d.data());
        return new InboundEvent(raw.detailType(), raw.source(), envelope);
    }

    /**
     * Converts the untyped payload into its record.
     *
     * @throws MalformedEventException if the payload does not match the record
     */
    public <T> T payload(InboundEvent event, Class<T> type) {
        JsonNode data = event.envelope().data();
        if (data == null || data.isNull() || data.isMissingNode()) {
            throw new MalformedEventException("Event " + event.detailType() + " has no data");
        }
        try {
            return mapper.treeToValue(data, type);
        } catch (JacksonException ex) {
            throw new MalformedEventException("Payload of " + event.detailType() + " does not match "
                    + type.getSimpleName(), ex);
        }
    }

    private static UUID toEventId(String detailType, String rawId) {
        try {
            return UUID.fromString(rawId);
        } catch (IllegalArgumentException notAUuid) {
            return UUID.nameUUIDFromBytes((detailType + "|" + rawId).getBytes(StandardCharsets.UTF_8));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RawMessage(@JsonProperty("detail-type") String detailType, String source, RawDetail detail) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RawDetail(String eventId, String type, Integer version, Instant occurredAt, UUID orgId, String producer,
                     String traceparent, JsonNode data) {
    }
}
