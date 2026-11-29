package com.teampulse.events;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Events published by the Event Tracking context: {@code event-tracking-service} and the
 * {@code streak-calculator} Lambda (source {@value EventTypes#SOURCE_TRACKING}).
 */
public final class TrackingEvents {

    private TrackingEvents() {
    }

    /** Target snapshot taken when the activity was logged, so later target edits do not rewrite history. */
    public record HabitTarget(BigDecimal value, String period) {
    }

    /**
     * An employee completed an activity (case-study step ④). Carries the org-path snapshot so team
     * aggregates do not shift when the employee later moves (Backend.md §6.1).
     *
     * @param habitId    the private habit the activity counts towards, or {@code null}
     * @param teamGoalId the team goal the activity counts towards, or {@code null}
     * @param sensitive  {@code true} keeps the activity out of every shared aggregate (rule P4)
     */
    public record ActivityCompleted(UUID activityId, UUID employeeId, UUID habitId, UUID teamGoalId,
                                    String activityType, boolean sensitive, BigDecimal quantity, String unit,
                                    LocalDate localDate, String timezone, String orgPath, HabitTarget habitTarget)
            implements DomainEvent {
        @Override public String eventName() { return EventTypes.ACTIVITY_COMPLETED; }
        @Override public UUID aggregateId() { return activityId; }
    }

    /** A previously completed activity was retracted (within 24 h); consumers compensate. */
    public record ActivityRetracted(UUID activityId, UUID employeeId, UUID habitId, UUID teamGoalId,
                                    String activityType, boolean sensitive, BigDecimal quantity, String unit,
                                    LocalDate localDate, String timezone, String orgPath, HabitTarget habitTarget)
            implements DomainEvent {
        @Override public String eventName() { return EventTypes.ACTIVITY_RETRACTED; }
        @Override public UUID aggregateId() { return activityId; }
    }

    /** Streak state after recomputation by {@code streak-calculator}. */
    public record StreakUpdated(UUID employeeId, UUID habitId, int current, int longest, String period,
                                String lastMetPeriod, String orgPath) implements DomainEvent {
        @Override public String eventName() { return EventTypes.STREAK_UPDATED; }
        @Override public UUID aggregateId() { return habitId; }
    }

    /** A streak crossed one of the milestones 3/7/14/30/60/100. */
    public record StreakMilestoneReached(UUID employeeId, UUID habitId, int milestone) implements DomainEvent {
        @Override public String eventName() { return EventTypes.STREAK_MILESTONE_REACHED; }
        @Override public UUID aggregateId() { return habitId; }
    }
}
