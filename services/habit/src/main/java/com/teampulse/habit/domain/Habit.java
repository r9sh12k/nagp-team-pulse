package com.teampulse.habit.domain;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A private wellness habit. Visible only to its owner (privacy rule P1): every lookup is by
 * {@code (id, ownerId)}, so another employee's habit is indistinguishable from a missing one.
 */
@Entity
@Table(name = "habit")
public class Habit extends BaseEntity {

    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "activity_type", nullable = false, length = 40, updatable = false)
    private String activityType;

    @Column(name = "unit", nullable = false, length = 20, updatable = false)
    private String unit;

    @Column(name = "target_value", nullable = false)
    private BigDecimal targetValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "period", nullable = false, length = 10)
    private HabitPeriod period;

    /** Comma-separated ISO days (MONDAY,...), empty = every day. */
    @Column(name = "schedule_days", nullable = false, length = 80)
    private String scheduleDays;

    @Column(name = "reminder_time")
    private LocalTime reminderTime;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private HabitStatus status = HabitStatus.ACTIVE;

    protected Habit() {
        // for JPA
    }

    /**
     * Creates a habit for {@code type}; the unit is fixed by the catalog entry.
     *
     * @throws InvalidRequestException if the activity type is inactive or the target is not plausible
     */
    public Habit(UUID ownerId, String name, ActivityType type, BigDecimal targetValue, HabitPeriod period,
                 Set<DayOfWeek> scheduleDays, LocalTime reminderTime, String timezone) {
        if (!type.isActive()) {
            throw new InvalidRequestException("activityType", "Activity type " + type.getCode() + " is not available");
        }
        this.ownerId = ownerId;
        this.activityType = type.getCode();
        this.unit = type.getUnit();
        this.timezone = timezone;
        update(name, targetValue, period, scheduleDays, reminderTime, type);
    }

    /** Updates the editable attributes; validates the target against the catalog bounds. */
    public final void update(String newName, BigDecimal newTarget, HabitPeriod newPeriod, Set<DayOfWeek> newDays,
                             LocalTime newReminderTime, ActivityType type) {
        requireNotArchived();
        if (newName == null || newName.isBlank() || newName.length() > 100) {
            throw new InvalidRequestException("name", "name must be 1-100 characters");
        }
        if (newTarget == null || newTarget.signum() <= 0) {
            throw new InvalidRequestException("targetValue", "targetValue must be positive");
        }
        HabitPeriod effectivePeriod = newPeriod == null ? HabitPeriod.DAILY : newPeriod;
        BigDecimal maxForPeriod = effectivePeriod == HabitPeriod.DAILY
                ? type.getMaxPerDay() : type.getMaxPerDay().multiply(BigDecimal.valueOf(7));
        if (newTarget.compareTo(maxForPeriod) > 0) {
            throw new InvalidRequestException("targetValue", "targetValue exceeds the plausible maximum " + maxForPeriod);
        }
        this.name = newName.trim();
        this.targetValue = newTarget;
        this.period = effectivePeriod;
        this.scheduleDays = encodeDays(newDays);
        this.reminderTime = newReminderTime;
    }

    public void pause() {
        requireNotArchived();
        if (status == HabitStatus.PAUSED) {
            throw new ConflictException("Habit is already paused");
        }
        status = HabitStatus.PAUSED;
    }

    public void resume() {
        if (status != HabitStatus.PAUSED) {
            throw new ConflictException("Only a paused habit can be resumed");
        }
        status = HabitStatus.ACTIVE;
    }

    /** Archiving is the API's DELETE: history (activities, streaks) stays, the habit stops being tracked. */
    public void archive() {
        requireNotArchived();
        status = HabitStatus.ARCHIVED;
    }

    private void requireNotArchived() {
        if (status == HabitStatus.ARCHIVED) {
            throw new ConflictException("Habit " + getId() + " is archived");
        }
    }

    private static String encodeDays(Set<DayOfWeek> days) {
        if (days == null || days.isEmpty()) {
            return "";
        }
        return EnumSet.copyOf(days).stream().map(Enum::name).collect(Collectors.joining(","));
    }

    public Set<DayOfWeek> getScheduleDays() {
        if (scheduleDays == null || scheduleDays.isEmpty()) {
            return EnumSet.noneOf(DayOfWeek.class);
        }
        return java.util.Arrays.stream(scheduleDays.split(",")).map(DayOfWeek::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public String getName() {
        return name;
    }

    public String getActivityType() {
        return activityType;
    }

    public String getUnit() {
        return unit;
    }

    public BigDecimal getTargetValue() {
        return targetValue;
    }

    public HabitPeriod getPeriod() {
        return period;
    }

    public LocalTime getReminderTime() {
        return reminderTime;
    }

    public String getTimezone() {
        return timezone;
    }

    public HabitStatus getStatus() {
        return status;
    }
}
