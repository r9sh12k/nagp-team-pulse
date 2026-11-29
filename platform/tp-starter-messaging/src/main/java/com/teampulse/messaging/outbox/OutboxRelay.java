package com.teampulse.messaging.outbox;

import com.teampulse.messaging.MessagingProperties;
import com.teampulse.messaging.publish.EventPublisher;
import com.teampulse.messaging.publish.EventPublisher.OutboundMessage;
import com.teampulse.messaging.publish.EventPublisher.PublishResult;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Relays pending outbox rows to the bus (ADR-016):
 * <ul>
 *   <li>polls every {@code pollInterval} (250 ms) and claims up to 10 rows with
 *       {@code FOR UPDATE SKIP LOCKED}, so several tasks relay concurrently without publishing the same
 *       row in the same cycle;</li>
 *   <li>failed entries are retried with exponential backoff (1 s × 2^attempts, capped at 5 min);</li>
 *   <li>rows that exhaust {@code maxAttempts} stay in the table (never silently dropped) and keep
 *       {@code outbox_oldest_age_seconds} high, which pages the on-call (alarm > 60 s).</li>
 * </ul>
 * Delivery is at-least-once: a crash between publish and commit re-publishes, and consumers
 * de-duplicate on the event id.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(5);

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final EventPublisher publisher;
    private final MessagingProperties.Outbox settings;
    private final AtomicLong pending = new AtomicLong();
    private final AtomicLong oldestAgeSeconds = new AtomicLong();
    private final Counter published;
    private final Counter failed;

    public OutboxRelay(JdbcClient jdbc, TransactionTemplate tx, EventPublisher publisher,
                       MessagingProperties.Outbox settings, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.publisher = publisher;
        this.settings = settings;
        this.published = meters.counter("outbox_published_total");
        this.failed = meters.counter("outbox_publish_failures_total");
        Gauge.builder("outbox_pending", pending, AtomicLong::get).register(meters);
        Gauge.builder("outbox_oldest_age_seconds", oldestAgeSeconds, AtomicLong::get).register(meters);
    }

    /** One relay cycle; returns the number of rows claimed (for tests). */
    @Scheduled(fixedDelayString = "${teampulse.events.outbox.poll-interval:250ms}")
    public int relay() {
        try {
            Integer claimed = tx.execute(status -> relayBatch());
            return claimed == null ? 0 : claimed;
        } catch (RuntimeException ex) {
            // Never let an exception kill the scheduler thread; the next cycle retries.
            log.error("Outbox relay cycle failed", ex);
            return 0;
        }
    }

    private int relayBatch() {
        List<OutboundMessage> batch = jdbc.sql("""
                        SELECT id, event_type, payload::text FROM outbox
                        WHERE published_at IS NULL AND next_attempt_at <= now() AND attempts < :maxAttempts
                        ORDER BY next_attempt_at
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED""")
                .param("maxAttempts", settings.maxAttempts())
                .param("limit", settings.batchSize())
                .query((rs, n) -> new OutboundMessage(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)))
                .list();
        if (batch.isEmpty()) {
            return 0;
        }
        for (PublishResult result : publisher.publish(batch)) {
            if (result.success()) {
                markPublished(result.id());
            } else {
                markFailed(result.id(), result.error());
            }
        }
        return batch.size();
    }

    private void markPublished(UUID id) {
        jdbc.sql("UPDATE outbox SET published_at = now(), last_error = NULL WHERE id = :id").param("id", id).update();
        published.increment();
    }

    private void markFailed(UUID id, String error) {
        failed.increment();
        log.warn("Outbox entry {} not published: {}", id, error);
        jdbc.sql("""
                        UPDATE outbox
                        SET attempts = attempts + 1,
                            last_error = left(:error, 1000),
                            next_attempt_at = now() + least(interval '1 second' * power(2, attempts),
                                                            make_interval(secs => :maxBackoff))
                        WHERE id = :id""")
                .param("error", error == null ? "unknown" : error)
                .param("maxBackoff", MAX_BACKOFF.toSeconds())
                .param("id", id)
                .update();
    }

    /** Refreshes the lag gauges; cheap thanks to the partial index on pending rows. */
    @Scheduled(fixedDelayString = "${teampulse.events.outbox.metrics-interval:15s}")
    public void refreshMetrics() {
        try {
            jdbc.sql("""
                            SELECT count(*), coalesce(extract(epoch FROM now() - min(occurred_at)), 0)
                            FROM outbox WHERE published_at IS NULL""")
                    .query(rs -> {
                        pending.set(rs.getLong(1));
                        oldestAgeSeconds.set((long) rs.getDouble(2));
                    });
        } catch (RuntimeException ex) {
            log.warn("Could not refresh outbox metrics: {}", ex.getMessage());
        }
    }

    /** Deletes published rows after the retention period (default 7 days). */
    @Scheduled(cron = "${teampulse.events.outbox.cleanup-cron:0 17 3 * * *}")
    public void purgePublished() {
        int deleted = jdbc.sql("DELETE FROM outbox WHERE published_at < now() - make_interval(secs => :secs)")
                .param("secs", settings.retention().toSeconds())
                .update();
        log.info("Purged {} published outbox rows", deleted);
    }
}
