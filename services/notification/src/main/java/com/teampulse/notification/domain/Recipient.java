package com.teampulse.notification.domain;

import com.teampulse.events.IdentityEvents.EmployeeProfile;
import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.ZoneId;
import java.util.UUID;

/** Recipient projection from {@code Employee*} events (P6.1); keyed by the employee id. */
@Entity
@Table(name = "recipient")
public class Recipient extends BaseEntity {

    @Column(name = "email", nullable = false, length = 320)
    private String email;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Column(name = "home_path")
    private String homePath;

    protected Recipient() {
        // for JPA
    }

    public static Recipient from(EmployeeProfile profile) {
        Recipient recipient = new Recipient(profile.employeeId());
        recipient.apply(profile);
        return recipient;
    }

    private Recipient(UUID employeeId) {
        super(employeeId);
    }

    public final void apply(EmployeeProfile profile) {
        this.email = profile.email();
        this.displayName = profile.displayName();
        this.timezone = profile.timezone();
        this.homePath = profile.homePath();
    }

    public void moveTo(String newHomePath) {
        this.homePath = newHomePath;
    }

    public ZoneId zone() {
        return ZoneId.of(timezone);
    }

    public String getEmail() { return email; }
    public String getDisplayName() { return displayName; }
    public String getTimezone() { return timezone; }
    public String getHomePath() { return homePath; }
}
