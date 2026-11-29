package com.teampulse.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * {@code teampulse.events.*} configuration. Static per environment, set through task-definition
 * environment variables (the ECS equivalent of ConfigMaps, ADR-024).
 *
 * @param source    EventBridge source of this producer, e.g. {@code teampulse.tracking}
 * @param producer  {@code <service>@<version>} written into every envelope
 * @param busName   EventBridge bus, {@code teampulse-bus}. Locally, {@code AWS_ENDPOINT_URL_EVENTBRIDGE}
 *                  points the SDK at the local event router, so the same publisher runs everywhere.
 * @param queue     this service's consumer queue; consumption is disabled when blank
 * @param consumerName name recorded in {@code processed_message} for de-duplication
 * @param outbox    outbox relay settings
 */
@ConfigurationProperties("teampulse.events")
public record MessagingProperties(
        String source,
        String producer,
        String busName,
        String queue,
        String consumerName,
        Outbox outbox) {

    public MessagingProperties {
        busName = busName == null ? "teampulse-bus" : busName;
        outbox = outbox == null ? new Outbox(false, null, 0, 0, null) : outbox;
    }

    /**
     * @param enabled        only producers enable the relay (they own an {@code outbox} table)
     * @param pollInterval   relay cadence, default 250 ms (ADR-016)
     * @param batchSize      rows per cycle, default 10 (the {@code PutEvents} maximum)
     * @param maxAttempts    attempts before a row is parked for operator attention, default 20
     * @param retention      published rows are deleted after this, default 7 days
     */
    public record Outbox(boolean enabled, Duration pollInterval, int batchSize, int maxAttempts, Duration retention) {
        public Outbox {
            pollInterval = pollInterval == null ? Duration.ofMillis(250) : pollInterval;
            batchSize = batchSize <= 0 ? 10 : Math.min(batchSize, 10);
            maxAttempts = maxAttempts <= 0 ? 20 : maxAttempts;
            retention = retention == null ? Duration.ofDays(7) : retention;
        }
    }
}
