package com.teampulse.notification.domain;

import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * An inbox entry. {@code referenceKey} is unique per recipient (e.g. {@code badge:WEEK_WARRIOR},
 * {@code reminder:<habit>:<date>}), which de-duplicates redelivered events and repeated ticks (P6.2).
 * Retained 90 days.
 */
@Entity
@Table(name = "notification")
public class Notification extends BaseEntity {

    @Column(name = "recipient_id", nullable = false, updatable = false)
    private UUID recipientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30, updatable = false)
    private NotificationType type;

    @Column(name = "reference_key", nullable = false, length = 200, updatable = false)
    private String referenceKey;

    @Column(name = "title", nullable = false, length = 200, updatable = false)
    private String title;

    @Column(name = "body", nullable = false, length = 1000, updatable = false)
    private String body;

    @Column(name = "read_at")
    private Instant readAt;

    protected Notification() {
        // for JPA
    }

    public Notification(UUID recipientId, NotificationType type, String referenceKey, Templates.Message message) {
        this.recipientId = recipientId;
        this.type = type;
        this.referenceKey = referenceKey;
        this.title = message.title();
        this.body = message.body();
    }

    /** Marking as read is idempotent. */
    public void markRead(Instant now) {
        if (readAt == null) {
            readAt = now;
        }
    }

    public UUID getRecipientId() { return recipientId; }
    public NotificationType getType() { return type; }
    public String getReferenceKey() { return referenceKey; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public Instant getReadAt() { return readAt; }
}
