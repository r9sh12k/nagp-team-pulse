package com.teampulse.notification.application;

import com.teampulse.notification.domain.Notification;
import com.teampulse.notification.domain.NotificationPreference;
import com.teampulse.notification.domain.NotificationType;
import com.teampulse.notification.infrastructure.persistence.NotificationRepository;
import com.teampulse.notification.infrastructure.persistence.PreferenceRepository;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.security.CurrentUser;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Set;
import java.util.UUID;

/** The caller's inbox and preferences (P6.1). Owner-only: the recipient always comes from the token. */
@Service
@Transactional
public class InboxService {

    private final NotificationRepository notifications;
    private final PreferenceRepository preferences;
    private final Clock clock;

    public InboxService(NotificationRepository notifications, PreferenceRepository preferences, Clock clock) {
        this.notifications = notifications;
        this.preferences = preferences;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Inbox inbox(boolean unreadOnly, PageQuery page) {
        UUID me = CurrentUser.require().employeeId();
        Specification<Notification> filter = (root, query, cb) -> cb.equal(root.get("recipientId"), me);
        if (unreadOnly) {
            filter = filter.and((root, query, cb) -> cb.isNull(root.get("readAt")));
        }
        CursorPage<NotificationView> items = KeysetPaging.page(notifications, filter, page, NotificationView::of);
        return new Inbox(items.items(), items.nextCursor(), notifications.countByRecipientIdAndReadAtIsNull(me));
    }

    public void markRead(UUID notificationId) {
        UUID me = CurrentUser.require().employeeId();
        notifications.findByIdAndRecipientId(notificationId, me)
                .orElseThrow(() -> ResourceNotFoundException.of("Notification", notificationId))
                .markRead(clock.instant());
    }

    public int markAllRead() {
        return notifications.markAllRead(CurrentUser.require().employeeId(), clock.instant());
    }

    @Transactional(readOnly = true)
    public PreferenceView preferences() {
        UUID me = CurrentUser.require().employeeId();
        return PreferenceView.of(preferences.findById(me).orElseGet(() -> NotificationPreference.defaultsFor(me)));
    }

    /** Preference changes apply to the next dispatch (P6.1). */
    public PreferenceView updatePreferences(PreferenceView request) {
        UUID me = CurrentUser.require().employeeId();
        NotificationPreference preference = preferences.findById(me)
                .orElseGet(() -> preferences.save(NotificationPreference.defaultsFor(me)));
        preference.update(request.emailEnabled(), request.quietStart(), request.quietEnd(), request.emailOptOuts());
        return PreferenceView.of(preference);
    }

    /** Inbox page with the unread count for the SPA's badge. */
    public record Inbox(java.util.List<NotificationView> items, String nextCursor, long unreadCount) {
    }

    public record NotificationView(UUID id, NotificationType type, String title, String body, Instant createdAt,
                                   Instant readAt) {
        static NotificationView of(Notification n) {
            return new NotificationView(n.getId(), n.getType(), n.getTitle(), n.getBody(), n.getCreatedAt(), n.getReadAt());
        }
    }

    public record PreferenceView(boolean emailEnabled, LocalTime quietStart, LocalTime quietEnd,
                                 Set<NotificationType> emailOptOuts) {
        static PreferenceView of(NotificationPreference p) {
            return new PreferenceView(p.isEmailEnabled(), p.getQuietStart(), p.getQuietEnd(), p.emailOptOutSet());
        }
    }
}
