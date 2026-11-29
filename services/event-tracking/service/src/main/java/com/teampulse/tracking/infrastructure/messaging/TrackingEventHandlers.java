package com.teampulse.tracking.infrastructure.messaging;

import com.teampulse.events.EventTypes;
import com.teampulse.events.HabitEvents.ActivityTypeChanged;
import com.teampulse.events.HabitEvents.HabitArchived;
import com.teampulse.events.HabitEvents.HabitCreated;
import com.teampulse.events.HabitEvents.HabitUpdated;
import com.teampulse.events.HabitEvents.TeamGoalArchived;
import com.teampulse.events.HabitEvents.TeamGoalCreated;
import com.teampulse.events.HabitEvents.TeamGoalUpdated;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.messaging.consume.EventHandler;
import com.teampulse.tracking.application.ProjectionService;
import com.teampulse.tracking.application.TrackingErasureService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Consumers of the {@code event-tracking-service} queue (routing.yaml): habit, team-goal and catalog
 * projections (P3.1) and the erasure saga step.
 */
@Configuration(proxyBeanMethods = false)
public class TrackingEventHandlers {

    @Bean
    EventHandler<HabitCreated> habitCreated(ProjectionService p) {
        return EventHandler.of("habit_created", EventTypes.HABIT_CREATED, HabitCreated.class,
                e -> p.applyHabit(e.data().habit()));
    }

    @Bean
    EventHandler<HabitUpdated> habitUpdated(ProjectionService p) {
        return EventHandler.of("habit_updated", EventTypes.HABIT_UPDATED, HabitUpdated.class,
                e -> p.applyHabit(e.data().habit()));
    }

    @Bean
    EventHandler<HabitArchived> habitArchived(ProjectionService p) {
        return EventHandler.of("habit_archived", EventTypes.HABIT_ARCHIVED, HabitArchived.class,
                e -> p.applyHabit(e.data().habit()));
    }

    @Bean
    EventHandler<TeamGoalCreated> teamGoalCreated(ProjectionService p) {
        return EventHandler.of("team_goal_created", EventTypes.TEAM_GOAL_CREATED, TeamGoalCreated.class,
                e -> p.applyTeamGoal(e.data().goal()));
    }

    @Bean
    EventHandler<TeamGoalUpdated> teamGoalUpdated(ProjectionService p) {
        return EventHandler.of("team_goal_updated", EventTypes.TEAM_GOAL_UPDATED, TeamGoalUpdated.class,
                e -> p.applyTeamGoal(e.data().goal()));
    }

    @Bean
    EventHandler<TeamGoalArchived> teamGoalArchived(ProjectionService p) {
        return EventHandler.of("team_goal_archived", EventTypes.TEAM_GOAL_ARCHIVED, TeamGoalArchived.class,
                e -> p.applyTeamGoal(e.data().goal()));
    }

    @Bean
    EventHandler<ActivityTypeChanged> activityTypeChanged(ProjectionService p) {
        return EventHandler.of("activity_type_changed", EventTypes.ACTIVITY_TYPE_CHANGED, ActivityTypeChanged.class,
                e -> p.applyActivityType(e.data()));
    }

    @Bean
    EventHandler<EmployeeOffboarded> employeeOffboarded(TrackingErasureService erasure) {
        return EventHandler.of("employee_offboarded", EventTypes.EMPLOYEE_OFFBOARDED, EmployeeOffboarded.class,
                e -> erasure.erase(e.data().employeeId()));
    }
}
