package com.teampulse.notification.application;

import com.teampulse.notification.domain.Notification;
import com.teampulse.notification.domain.NotificationPreference;
import com.teampulse.notification.domain.NotificationType;
import com.teampulse.notification.domain.Recipient;
import com.teampulse.notification.domain.Templates;
import com.teampulse.notification.domain.TimeRules;
import com.teampulse.notification.infrastructure.persistence.NotificationRepository;
import com.teampulse.notification.infrastructure.persistence.PreferenceRepository;
import com.teampulse.notification.infrastructure.persistence.RecipientRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates notifications (P6.2): one inbox entry per (recipient, reference key) — so duplicate events and
 * repeated ticks produce exactly one notification — plus an email dispatch job when the recipient's
 * preferences allow it, deferred past their quiet hours.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final RecipientRepository recipients;
    private final PreferenceRepository preferences;
    private final NotificationRepository notifications;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final MeterRegistry meters;

    public NotificationService(RecipientRepository recipients, PreferenceRepository preferences,
                               NotificationRepository notifications, JdbcClient jdbc, Clock clock, MeterRegistry meters) {
        this.recipients = recipients;
        this.preferences = preferences;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.clock = clock;
        this.meters = meters;
    }

    /**
     * Notifies one recipient.
     *
     * @return {@code true} if a new notification was created
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean notify(UUID recipientId, NotificationType type, String referenceKey, Map<String, String> params) {
        Optional<Recipient> recipient = recipients.findById(recipientId);
        if (recipient.isEmpty()) {
            log.debug("Skipping {} for an unknown recipient (not yet projected or erased)", type);
            return false;
        }
        if (notifications.existsByRecipientIdAndReferenceKey(recipientId, referenceKey)) {
            return false;
        }
        // Flush now: the dispatch job below is written with plain JDBC and references this row by foreign key,
        // and Hibernate would otherwise defer the INSERT until commit (FK violation → the whole event is lost).
        Notification notification = notifications.saveAndFlush(new Notification(recipientId, type, referenceKey,
                Templates.render(type, params)));

        NotificationPreference preference = preferences.findById(recipientId)
                .orElseGet(() -> NotificationPreference.defaultsFor(recipientId));
        if (preference.wantsEmail(type)) {
            Instant notBefore = TimeRules.nextAllowed(clock.instant(), recipient.get().zone(),
                    preference.getQuietStart(), preference.getQuietEnd());
            jdbc.sql("""
                            INSERT INTO dispatch_job (id, org_id, notification_id, channel, status, not_before, next_attempt_at)
                            VALUES (:id, :org, :notification, 'EMAIL', 'PENDING', :notBefore, :notBefore)""")
                    .param("id", com.teampulse.events.UuidV7.next())
                    .param("org", recipient.get().getOrgId())
                    .param("notification", notification.getId())
                    .param("notBefore", Timestamp.from(notBefore))
                    .update();
        }
        meters.counter("notifications_created_total", "type", type.name()).increment();
        return true;
    }
}
