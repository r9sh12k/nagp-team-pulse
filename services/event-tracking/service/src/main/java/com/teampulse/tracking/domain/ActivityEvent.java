package com.teampulse.tracking.domain;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One logged activity (case-study step ③). Stored in {@code activity_event}, partitioned monthly by
 * {@code local_date}; partitions older than 13 months are dropped (ADR-030).
 *
 * <p>The org-path and target snapshots are taken at logging time so historical aggregates and streaks
 * do not shift when the employee moves teams or edits a target (ADR-017).
 */
@Entity
@Table(name = "activity_event")
public class ActivityEvent extends BaseEntity {

    /** Retraction is allowed for 24 hours after logging (P3.6). */
    public static final Duration RETRACTION_WINDOW = Duration.ofHours(24);

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "habit_id", updatable = false)
    private UUID habitId;

    @Column(name = "team_goal_id", updatable = false)
    private UUID teamGoalId;

    @Column(name = "activity_type", nullable = false, length = 40, updatable = false)
    private String activityType;

    @Column(name = "sensitive", nullable = false, updatable = false)
    private boolean sensitive;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Column(name = "unit", nullable = false, length = 20, updatable = false)
    private String unit;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "local_date", nullable = false, updatable = false)
    private LocalDate localDate;

    @Column(name = "timezone", nullable = false, length = 64, updatable = false)
    private String timezone;

    @Column(name = "org_path", updatable = false)
    private String orgPath;

    @Column(name = "target_value", updatable = false)
    private BigDecimal targetValue;

    @Column(name = "target_period", length = 10, updatable = false)
    private String targetPeriod;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 12, updatable = false)
    private ActivitySource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private ActivityStatus status = ActivityStatus.COMPLETED;

    @Column(name = "retracted_at")
    private Instant retractedAt;

    protected ActivityEvent() {
        // for JPA
    }

    public ActivityEvent(ActivityFacts facts) {
        this.employeeId = facts.employeeId();
        this.habitId = facts.habitId();
        this.teamGoalId = facts.teamGoalId();
        this.activityType = facts.activityType();
        this.sensitive = facts.sensitive();
        this.quantity = facts.quantity();
        this.unit = facts.unit();
        this.occurredAt = facts.occurredAt();
        this.localDate = facts.localDate();
        this.timezone = facts.timezone();
        this.orgPath = facts.orgPath();
        this.targetValue = facts.targetValue();
        this.targetPeriod = facts.targetPeriod();
        this.source = facts.source();
    }

    /**
     * Retracts the activity.
     *
     * @return {@code false} if it was already retracted (retraction is idempotent)
     * @throws ConflictException after the 24-hour window
     */
    public boolean retract(Instant now) {
        if (status == ActivityStatus.RETRACTED) {
            return false;
        }
        if (getCreatedAt() != null && now.isAfter(getCreatedAt().plus(RETRACTION_WINDOW))) {
            throw new ConflictException("Activities can only be retracted within 24 hours");
        }
        status = ActivityStatus.RETRACTED;
        retractedAt = now;
        return true;
    }

    /** Immutable facts of a new activity, validated by {@link ActivityRules} beforehand. */
    public record ActivityFacts(UUID employeeId, UUID habitId, UUID teamGoalId, String activityType, boolean sensitive,
                                BigDecimal quantity, String unit, Instant occurredAt, LocalDate localDate,
                                String timezone, String orgPath, BigDecimal targetValue, String targetPeriod,
                                ActivitySource source) {
    }

    public UUID getEmployeeId() { return employeeId; }
    public UUID getHabitId() { return habitId; }
    public UUID getTeamGoalId() { return teamGoalId; }
    public String getActivityType() { return activityType; }
    public boolean isSensitive() { return sensitive; }
    public BigDecimal getQuantity() { return quantity; }
    public String getUnit() { return unit; }
    public Instant getOccurredAt() { return occurredAt; }
    public LocalDate getLocalDate() { return localDate; }
    public String getTimezone() { return timezone; }
    public String getOrgPath() { return orgPath; }
    public BigDecimal getTargetValue() { return targetValue; }
    public String getTargetPeriod() { return targetPeriod; }
    public ActivitySource getSource() { return source; }
    public ActivityStatus getStatus() { return status; }
    public Instant getRetractedAt() { return retractedAt; }
}
