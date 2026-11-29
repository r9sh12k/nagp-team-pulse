package com.teampulse.events;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Events published by {@code habit-service} (source {@value EventTypes#SOURCE_HABIT}). */
public final class HabitEvents {

    private HabitEvents() {
    }

    /**
     * Event-carried state of a private habit (ADR-017): consumers build projections without calling back.
     *
     * @param reminderTime local time {@code HH:mm} in {@code timezone}, or {@code null} for no reminder
     * @param version      entity version; consumers ignore snapshots older than the one they hold
     */
    public record HabitSnapshot(UUID habitId, UUID ownerId, String activityType, String unit,
                                BigDecimal targetValue, String period, String reminderTime, String timezone,
                                String status, long version) {
    }

    public record HabitCreated(HabitSnapshot habit) implements DomainEvent {
        @Override public String eventName() { return EventTypes.HABIT_CREATED; }
        @Override public UUID aggregateId() { return habit.habitId(); }
    }

    public record HabitUpdated(HabitSnapshot habit) implements DomainEvent {
        @Override public String eventName() { return EventTypes.HABIT_UPDATED; }
        @Override public UUID aggregateId() { return habit.habitId(); }
    }

    public record HabitArchived(HabitSnapshot habit) implements DomainEvent {
        @Override public String eventName() { return EventTypes.HABIT_ARCHIVED; }
        @Override public UUID aggregateId() { return habit.habitId(); }
    }

    /** Event-carried state of a team goal scoped to an organization node. */
    public record TeamGoalSnapshot(UUID goalId, UUID nodeId, String nodePath, String name, String activityType,
                                   String unit, BigDecimal targetValue, String period, LocalDate startDate,
                                   LocalDate endDate, String status, long version) {
    }

    public record TeamGoalCreated(TeamGoalSnapshot goal) implements DomainEvent {
        @Override public String eventName() { return EventTypes.TEAM_GOAL_CREATED; }
        @Override public UUID aggregateId() { return goal.goalId(); }
    }

    public record TeamGoalUpdated(TeamGoalSnapshot goal) implements DomainEvent {
        @Override public String eventName() { return EventTypes.TEAM_GOAL_UPDATED; }
        @Override public UUID aggregateId() { return goal.goalId(); }
    }

    public record TeamGoalArchived(TeamGoalSnapshot goal) implements DomainEvent {
        @Override public String eventName() { return EventTypes.TEAM_GOAL_ARCHIVED; }
        @Override public UUID aggregateId() { return goal.goalId(); }
    }

    /**
     * A catalog entry changed. {@code sensitive} types never leave personal scope (privacy rule P4).
     * The aggregate id is a name-based UUID of the code so the outbox can key on it.
     */
    public record ActivityTypeChanged(String code, String name, String unit, boolean sensitive,
                                      BigDecimal maxPerEvent, BigDecimal maxPerDay, boolean active)
            implements DomainEvent {
        @Override public String eventName() { return EventTypes.ACTIVITY_TYPE_CHANGED; }
        @Override public UUID aggregateId() { return UUID.nameUUIDFromBytes(code.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    }
}
