package com.teampulse.notification.domain;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.LocalTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Channel preferences of one employee (P6.1): email on/off, quiet hours and per-type email opt-outs.
 * The in-app inbox is always on (it is silent). Defaults: email on, quiet 22:00-07:00.
 */
@Entity
@Table(name = "notification_preference")
public class NotificationPreference extends BaseEntity {

    @Column(name = "email_enabled", nullable = false)
    private boolean emailEnabled = true;

    @Column(name = "quiet_start")
    private LocalTime quietStart = LocalTime.of(22, 0);

    @Column(name = "quiet_end")
    private LocalTime quietEnd = LocalTime.of(7, 0);

    /** Comma-separated {@link NotificationType}s that never go out by email. */
    @Column(name = "email_opt_outs", nullable = false, length = 300)
    private String emailOptOuts = "";

    protected NotificationPreference() {
        // for JPA
    }

    public static NotificationPreference defaultsFor(UUID employeeId) {
        return new NotificationPreference(employeeId);
    }

    private NotificationPreference(UUID employeeId) {
        super(employeeId);
    }

    public void update(boolean newEmailEnabled, LocalTime newQuietStart, LocalTime newQuietEnd,
                       Set<NotificationType> newOptOuts) {
        // Half a window has no meaning, and an empty one (start == end) would read as "always quiet" to
        // TimeRules and hold every email until the same time the next day.
        if ((newQuietStart == null) != (newQuietEnd == null)) {
            throw new InvalidRequestException("quietEnd", "Set both quiet-hours times, or neither");
        }
        if (newQuietStart != null && newQuietStart.equals(newQuietEnd)) {
            throw new InvalidRequestException("quietEnd", "Quiet hours must start and end at different times");
        }
        this.emailEnabled = newEmailEnabled;
        this.quietStart = newQuietStart;
        this.quietEnd = newQuietEnd;
        this.emailOptOuts = newOptOuts == null ? "" : newOptOuts.stream().map(Enum::name).sorted().collect(Collectors.joining(","));
    }

    /** {@code true} if a notification of this type may be emailed at all. */
    public boolean wantsEmail(NotificationType type) {
        return emailEnabled && !emailOptOutSet().contains(type);
    }

    public Set<NotificationType> emailOptOutSet() {
        if (emailOptOuts == null || emailOptOuts.isBlank()) {
            return EnumSet.noneOf(NotificationType.class);
        }
        return Arrays.stream(emailOptOuts.split(",")).map(NotificationType::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(NotificationType.class)));
    }

    public boolean isEmailEnabled() { return emailEnabled; }
    public LocalTime getQuietStart() { return quietStart; }
    public LocalTime getQuietEnd() { return quietEnd; }
}
