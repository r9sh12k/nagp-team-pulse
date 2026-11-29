package com.teampulse.messaging.consume;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.UUID;

/**
 * Consumer-side de-duplication on {@code (event_id, consumer)} (Backend.md §7.1). The insert runs in
 * the handler's transaction: if the handler fails, the marker rolls back and the retry is processed.
 */
public class ProcessedMessageStore {

    static final int RETENTION_DAYS = 35;

    private final JdbcClient jdbc;

    public ProcessedMessageStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records that {@code consumer} processed {@code eventId}.
     *
     * @return {@code true} if this is the first time, {@code false} for a duplicate delivery
     */
    public boolean markProcessed(UUID eventId, String consumer) {
        return jdbc.sql("""
                        INSERT INTO processed_message (event_id, consumer) VALUES (:eventId, :consumer)
                        ON CONFLICT (event_id, consumer) DO NOTHING""")
                .param("eventId", eventId)
                .param("consumer", consumer)
                .update() == 1;
    }

    /**
     * Markers are only needed while a message can still be redelivered or replayed; they are kept
     * {@value #RETENTION_DAYS} days, matching the EventBridge archive retention (ADR-030).
     */
    @Scheduled(cron = "${teampulse.events.processed-cleanup-cron:0 37 3 * * *}")
    public void purgeExpired() {
        jdbc.sql("DELETE FROM processed_message WHERE processed_at < now() - make_interval(days => :days)")
                .param("days", RETENTION_DAYS)
                .update();
    }
}
