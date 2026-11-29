package com.teampulse.events;

/**
 * Canonical event names and EventBridge sources. Keep in sync with
 * {@code teampulse-infra/events/routing.yaml}, which routes these detail-types to consumer queues.
 */
public final class EventTypes {

    // --- Sources (EventBridge "source" field), one per bounded context -------------------------
    public static final String SOURCE_IDENTITY = "teampulse.identity";
    public static final String SOURCE_HABIT = "teampulse.habit";
    public static final String SOURCE_TRACKING = "teampulse.tracking";
    public static final String SOURCE_CHALLENGE = "teampulse.challenge";
    public static final String SOURCE_INSIGHT = "teampulse.insight";
    public static final String SOURCE_NOTIFICATION = "teampulse.notification";
    public static final String SOURCE_SCHEDULER = "teampulse.scheduler";

    // --- Identity --------------------------------------------------------------------------------
    public static final String ORG_NODE_CREATED = "OrgNodeCreated";
    public static final String ORG_NODE_UPDATED = "OrgNodeUpdated";
    public static final String ORG_NODE_MOVED = "OrgNodeMoved";
    public static final String ORG_NODE_ARCHIVED = "OrgNodeArchived";
    public static final String EMPLOYEE_ONBOARDED = "EmployeeOnboarded";
    public static final String EMPLOYEE_UPDATED = "EmployeeUpdated";
    public static final String EMPLOYEE_MOVED = "EmployeeMoved";
    public static final String EMPLOYEE_OFFBOARDED = "EmployeeOffboarded";
    public static final String ROLE_GRANTS_CHANGED = "RoleGrantsChanged";
    public static final String ERASURE_COMPLETED = "ErasureCompleted";

    // --- Habit -----------------------------------------------------------------------------------
    public static final String HABIT_CREATED = "HabitCreated";
    public static final String HABIT_UPDATED = "HabitUpdated";
    public static final String HABIT_ARCHIVED = "HabitArchived";
    public static final String TEAM_GOAL_CREATED = "TeamGoalCreated";
    public static final String TEAM_GOAL_UPDATED = "TeamGoalUpdated";
    public static final String TEAM_GOAL_ARCHIVED = "TeamGoalArchived";
    public static final String ACTIVITY_TYPE_CHANGED = "ActivityTypeChanged";

    // --- Event tracking / streaks ------------------------------------------------------------------
    public static final String ACTIVITY_COMPLETED = "ActivityCompleted";
    public static final String ACTIVITY_RETRACTED = "ActivityRetracted";
    public static final String STREAK_UPDATED = "StreakUpdated";
    public static final String STREAK_MILESTONE_REACHED = "StreakMilestoneReached";

    // --- Challenge ---------------------------------------------------------------------------------
    public static final String CHALLENGE_PUBLISHED = "ChallengePublished";
    public static final String CHALLENGE_UPDATED = "ChallengeUpdated";
    public static final String CHALLENGE_CANCELLED = "ChallengeCancelled";
    public static final String CHALLENGE_COMPLETED = "ChallengeCompleted";
    public static final String CHALLENGE_JOINED = "ChallengeJoined";
    public static final String CHALLENGE_LEFT = "ChallengeLeft";
    public static final String CHALLENGE_PROGRESS_UPDATED = "ChallengeProgressUpdated";
    public static final String BADGE_RULES_PUBLISHED = "BadgeRulesPublished";
    public static final String BADGE_AWARDED = "BadgeAwarded";

    // --- Scheduler ticks (EventBridge Scheduler -> SQS, ADR-021) ------------------------------------
    public static final String REMINDER_TICK = "ReminderTick";
    public static final String CHALLENGE_CLOSE_OUT_TICK = "ChallengeCloseOutTick";

    private EventTypes() {
    }

    /** Builds the EventBridge detail-type for an event name and major version. */
    public static String detailType(String eventName, int version) {
        return eventName + ".v" + version;
    }

    /** Extracts the event name from a detail-type such as {@code ActivityCompleted.v1}. */
    public static String eventNameOf(String detailType) {
        int idx = detailType.lastIndexOf(".v");
        return idx < 0 ? detailType : detailType.substring(0, idx);
    }
}
