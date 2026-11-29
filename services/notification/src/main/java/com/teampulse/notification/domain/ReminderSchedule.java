package com.teampulse.notification.domain;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.LocalTime;
import java.util.UUID;

/** Reminder schedule projected from {@code Habit*} events (P6.3); keyed by the habit id. */
@Entity
@Table(name = "reminder_schedule")
public class ReminderSchedule extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "activity_type", nullable = false, length = 40)
    private String activityType;

    @Column(name = "reminder_time")
    private LocalTime reminderTime;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "source_version", nullable = false)
    private long sourceVersion;

    protected ReminderSchedule() {
        // for JPA
    }

    public static ReminderSchedule from(HabitSnapshot habit) {
        ReminderSchedule schedule = new ReminderSchedule(habit.habitId());
        schedule.copy(habit);
        return schedule;
    }

    private ReminderSchedule(UUID habitId) {
        super(habitId);
    }

    /** @return {@code false} for a stale snapshot */
    public boolean apply(HabitSnapshot habit) {
        if (habit.version() <= sourceVersion) {
            return false;
        }
        copy(habit);
        return true;
    }

    private void copy(HabitSnapshot h) {
        this.employeeId = h.ownerId();
        this.activityType = h.activityType();
        this.reminderTime = h.reminderTime() == null ? null : LocalTime.parse(h.reminderTime());
        this.timezone = h.timezone();
        this.active = "ACTIVE".equals(h.status()) && h.reminderTime() != null;
        this.sourceVersion = h.version();
    }

    public UUID getEmployeeId() { return employeeId; }
    public String getActivityType() { return activityType; }
    public LocalTime getReminderTime() { return reminderTime; }
    public String getTimezone() { return timezone; }
    public boolean isActive() { return active; }
}
