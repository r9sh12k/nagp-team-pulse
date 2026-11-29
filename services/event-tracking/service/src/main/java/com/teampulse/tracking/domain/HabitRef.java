package com.teampulse.tracking.domain;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Local projection of a habit (from {@code Habit*} events), used to validate activities without a
 * synchronous call to habit-service (ADR-010). Keyed by the habit id; {@code sourceVersion} guards
 * against stale, out-of-order snapshots (P3.1).
 */
@Entity
@Table(name = "habit_ref")
public class HabitRef extends BaseEntity {

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "activity_type", nullable = false, length = 40)
    private String activityType;

    @Column(name = "unit", nullable = false, length = 20)
    private String unit;

    @Column(name = "target_value", nullable = false)
    private BigDecimal targetValue;

    @Column(name = "period", nullable = false, length = 10)
    private String period;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "source_version", nullable = false)
    private long sourceVersion;

    protected HabitRef() {
        // for JPA
    }

    public static HabitRef from(HabitSnapshot snapshot) {
        HabitRef ref = new HabitRef(snapshot.habitId());
        ref.copy(snapshot);
        return ref;
    }

    private HabitRef(UUID habitId) {
        super(habitId);
    }

    /**
     * Applies a newer snapshot.
     *
     * @return {@code false} if the snapshot is older than (or equal to) the projected state
     */
    public boolean apply(HabitSnapshot snapshot) {
        if (snapshot.version() <= sourceVersion) {
            return false;
        }
        copy(snapshot);
        return true;
    }

    private void copy(HabitSnapshot s) {
        this.ownerId = s.ownerId();
        this.activityType = s.activityType();
        this.unit = s.unit();
        this.targetValue = s.targetValue();
        this.period = s.period();
        this.timezone = s.timezone();
        this.status = s.status();
        this.sourceVersion = s.version();
    }

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }

    public UUID getOwnerId() { return ownerId; }
    public String getActivityType() { return activityType; }
    public String getUnit() { return unit; }
    public BigDecimal getTargetValue() { return targetValue; }
    public String getPeriod() { return period; }
    public String getTimezone() { return timezone; }
    public String getStatus() { return status; }
    public long getSourceVersion() { return sourceVersion; }
}
