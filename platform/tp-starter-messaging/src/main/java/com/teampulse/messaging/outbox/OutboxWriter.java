package com.teampulse.messaging.outbox;

import com.teampulse.events.DomainEvent;
import com.teampulse.events.EventEnvelope;
import com.teampulse.events.UuidV7;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.messaging.MessagingProperties;
import com.teampulse.persistence.tenant.TeamPulseTenantResolver;
import com.teampulse.persistence.tenant.TenantContext;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Appends events to the {@code outbox} table in the <em>same</em> transaction as the business change
 * (transactional outbox, ADR-016). Either both commit or neither does, so no event is ever lost or
 * published for a rolled-back change.
 */
public class OutboxWriter {

    private final JdbcClient jdbc;
    private final EventCodec codec;
    private final TeamPulseTenantResolver tenantResolver;
    private final MessagingProperties properties;
    private final Clock clock;

    public OutboxWriter(JdbcClient jdbc, EventCodec codec, TeamPulseTenantResolver tenantResolver,
                        MessagingProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.codec = codec;
        this.tenantResolver = tenantResolver;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Records {@code event} for publication.
     *
     * @return the generated event id (UUIDv7)
     * @throws IllegalStateException if called outside a transaction or without a real tenant
     */
    public UUID append(DomainEvent event) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("OutboxWriter.append must run inside the business transaction");
        }
        UUID orgId = tenantResolver.resolveCurrentTenantIdentifier();
        if (TenantContext.SYSTEM.equals(orgId) || TeamPulseTenantResolver.UNBOUND.equals(orgId)) {
            throw new IllegalStateException("Events must belong to a real tenant; bind one with TenantContext");
        }

        Instant now = clock.instant();
        EventEnvelope<DomainEvent> envelope = new EventEnvelope<>(UuidV7.next(), event.eventName(),
                event.eventVersion(), now, orgId, properties.producer(), currentTraceparent(), event);

        jdbc.sql("""
                        INSERT INTO outbox (id, event_type, aggregate_id, payload, occurred_at, next_attempt_at)
                        VALUES (:id, :type, :aggregateId, CAST(:payload AS jsonb), :occurredAt, :occurredAt)""")
                .param("id", envelope.eventId())
                .param("type", envelope.detailType())
                .param("aggregateId", event.aggregateId())
                .param("payload", codec.envelopeJson(envelope))
                .param("occurredAt", Timestamp.from(now))
                .update();
        return envelope.eventId();
    }

    /**
     * W3C {@code traceparent} of the current span, so asynchronous hops join the request's trace
     * (ADR-023). Micrometer Tracing exposes the ids in the MDC.
     */
    private static String currentTraceparent() {
        String traceId = MDC.get("traceId");
        String spanId = MDC.get("spanId");
        if (traceId == null || spanId == null) {
            return null;
        }
        return "00-" + traceId + "-" + spanId + "-01";
    }
}
