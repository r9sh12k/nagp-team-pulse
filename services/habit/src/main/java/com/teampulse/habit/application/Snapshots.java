package com.teampulse.habit.application;

import com.teampulse.events.HabitEvents.ActivityTypeChanged;
import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.events.HabitEvents.TeamGoalSnapshot;
import com.teampulse.habit.domain.ActivityType;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.TeamGoal;

/**
 * Maps entities to event-carried state (ADR-017). Callers flush first so {@code version} is the
 * persisted one — consumers use it to ignore stale snapshots.
 */
public final class Snapshots {

    private Snapshots() {
    }

    public static HabitSnapshot of(Habit h) {
        return new HabitSnapshot(h.getId(), h.getOwnerId(), h.getActivityType(), h.getUnit(), h.getTargetValue(),
                h.getPeriod().name(), h.getReminderTime() == null ? null : h.getReminderTime().toString(),
                h.getTimezone(), h.getStatus().name(), h.getVersion());
    }

    public static TeamGoalSnapshot of(TeamGoal g) {
        return new TeamGoalSnapshot(g.getId(), g.getNodeId(), g.getNodePath(), g.getName(), g.getActivityType(),
                g.getUnit(), g.getTargetValue(), g.getPeriod().name(), g.getStartDate(), g.getEndDate(),
                g.getStatus().name(), g.getVersion());
    }

    public static ActivityTypeChanged of(ActivityType t) {
        return new ActivityTypeChanged(t.getCode(), t.getName(), t.getUnit(), t.isSensitive(), t.getMaxPerEvent(),
                t.getMaxPerDay(), t.isActive());
    }
}
