package com.teampulse.notification.infrastructure.messaging;

import com.teampulse.events.ChallengeEvents.BadgeAwarded;
import com.teampulse.events.ChallengeEvents.ChallengeCompleted;
import com.teampulse.events.ChallengeEvents.ChallengeProgressUpdated;
import com.teampulse.events.ChallengeEvents.ChallengePublished;
import com.teampulse.events.EventTypes;
import com.teampulse.events.HabitEvents.HabitArchived;
import com.teampulse.events.HabitEvents.HabitCreated;
import com.teampulse.events.HabitEvents.HabitUpdated;
import com.teampulse.events.IdentityEvents.EmployeeMoved;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.EmployeeOnboarded;
import com.teampulse.events.IdentityEvents.EmployeeUpdated;
import com.teampulse.events.SchedulerTick;
import com.teampulse.events.TrackingEvents.ActivityCompleted;
import com.teampulse.events.TrackingEvents.StreakMilestoneReached;
import com.teampulse.messaging.consume.EventHandler;
import com.teampulse.notification.application.MilestoneService;
import com.teampulse.notification.application.ProjectionService;
import com.teampulse.notification.application.ReminderService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Consumers of the {@code notification-service} queue (routing.yaml, Backend.md §5.7). */
@Configuration(proxyBeanMethods = false)
public class NotificationEventHandlers {

    // --- projections ------------------------------------------------------------------------------

    @Bean
    EventHandler<EmployeeOnboarded> employeeOnboarded(ProjectionService p) {
        return EventHandler.of("recipientOnboarded", EventTypes.EMPLOYEE_ONBOARDED, EmployeeOnboarded.class,
                e -> p.upsertRecipient(e.data().employee()));
    }

    @Bean
    EventHandler<EmployeeUpdated> employeeUpdated(ProjectionService p) {
        return EventHandler.of("recipientUpdated", EventTypes.EMPLOYEE_UPDATED, EmployeeUpdated.class,
                e -> p.upsertRecipient(e.data().employee()));
    }

    @Bean
    EventHandler<EmployeeMoved> employeeMoved(ProjectionService p) {
        return EventHandler.of("recipientMoved", EventTypes.EMPLOYEE_MOVED, EmployeeMoved.class,
                e -> p.moveRecipient(e.data().employeeId(), e.data().newHomePath()));
    }

    @Bean
    EventHandler<EmployeeOffboarded> employeeOffboarded(ProjectionService p) {
        return EventHandler.of("erasure", EventTypes.EMPLOYEE_OFFBOARDED, EmployeeOffboarded.class,
                e -> p.erase(e.data().employeeId()));
    }

    @Bean
    EventHandler<HabitCreated> habitCreated(ProjectionService p) {
        return EventHandler.of("scheduleCreated", EventTypes.HABIT_CREATED, HabitCreated.class,
                e -> p.applyHabit(e.data().habit()));
    }

    @Bean
    EventHandler<HabitUpdated> habitUpdated(ProjectionService p) {
        return EventHandler.of("scheduleUpdated", EventTypes.HABIT_UPDATED, HabitUpdated.class,
                e -> p.applyHabit(e.data().habit()));
    }

    @Bean
    EventHandler<HabitArchived> habitArchived(ProjectionService p) {
        return EventHandler.of("scheduleArchived", EventTypes.HABIT_ARCHIVED, HabitArchived.class,
                e -> p.applyHabit(e.data().habit()));
    }

    /** "Done today" marker so reminders are skipped for habits already logged. */
    @Bean
    EventHandler<ActivityCompleted> activityCompleted(ProjectionService p) {
        return EventHandler.of("completionMarker", EventTypes.ACTIVITY_COMPLETED, ActivityCompleted.class, e -> {
            if (e.data().habitId() != null) {
                p.markCompleted(e.data().habitId(), e.data().localDate());
            }
        });
    }

    // --- messages ---------------------------------------------------------------------------------

    @Bean
    EventHandler<BadgeAwarded> badgeAwarded(MilestoneService m) {
        return EventHandler.of("badgeMessage", EventTypes.BADGE_AWARDED, BadgeAwarded.class, e -> m.onBadge(e.data()));
    }

    @Bean
    EventHandler<StreakMilestoneReached> streakMilestone(MilestoneService m) {
        return EventHandler.of("streakMessage", EventTypes.STREAK_MILESTONE_REACHED, StreakMilestoneReached.class,
                e -> m.onStreakMilestone(e.data()));
    }

    @Bean
    EventHandler<ChallengeProgressUpdated> challengeProgress(MilestoneService m) {
        return EventHandler.of("progressMessage", EventTypes.CHALLENGE_PROGRESS_UPDATED, ChallengeProgressUpdated.class,
                e -> m.onChallengeProgress(e.data()));
    }

    @Bean
    EventHandler<ChallengePublished> challengePublished(MilestoneService m) {
        return EventHandler.of("publishedFanOut", EventTypes.CHALLENGE_PUBLISHED, ChallengePublished.class,
                e -> m.onChallengePublished(e.data()));
    }

    @Bean
    EventHandler<ChallengeCompleted> challengeCompleted(MilestoneService m) {
        return EventHandler.of("podiumMessage", EventTypes.CHALLENGE_COMPLETED, ChallengeCompleted.class,
                e -> m.onChallengeCompleted(e.data()));
    }

    /** 15-minute EventBridge Scheduler tick (ADR-021). */
    @Bean
    EventHandler<SchedulerTick> reminderTick(ReminderService reminders) {
        return EventHandler.of("reminders", EventTypes.REMINDER_TICK, SchedulerTick.class,
                e -> reminders.onTick(e.data().scheduledTime()));
    }
}
