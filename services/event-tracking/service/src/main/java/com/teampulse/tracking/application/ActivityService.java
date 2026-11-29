package com.teampulse.tracking.application;

import com.teampulse.events.TrackingEvents.ActivityCompleted;
import com.teampulse.events.TrackingEvents.ActivityRetracted;
import com.teampulse.events.TrackingEvents.HabitTarget;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.persistence.idempotency.IdempotencyStore;
import com.teampulse.persistence.idempotency.IdempotentResult;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.tracking.domain.ActivityEvent;
import com.teampulse.tracking.domain.ActivityEvent.ActivityFacts;
import com.teampulse.tracking.domain.ActivityRules;
import com.teampulse.tracking.domain.ActivitySource;
import com.teampulse.tracking.domain.ActivityStatus;
import com.teampulse.tracking.domain.ActivityTypeRef;
import com.teampulse.tracking.domain.HabitRef;
import com.teampulse.tracking.domain.TeamGoalRef;
import com.teampulse.tracking.infrastructure.persistence.ActivityEventRepository;
import com.teampulse.tracking.infrastructure.persistence.ActivityTypeRefRepository;
import com.teampulse.tracking.infrastructure.persistence.TeamGoalRefRepository;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.filter.DateRange;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Activity capture (P3.2, P3.3, P3.6): validates an activity, stores it and appends
 * {@code ActivityCompleted} to the outbox <em>in one transaction</em> (ADR-016), so no accepted
 * activity is ever lost (durability SLO) and no event exists for a rejected one.
 */
@Service
@Transactional
public class ActivityService {

    static final String IDEMPOTENCY_SCOPE = "activities.create";

    private final ActivityEventRepository activities;
    private final ActivityTypeRefRepository types;
    private final TeamGoalRefRepository goals;
    private final ProjectionService projections;
    private final IdempotencyStore idempotency;
    private final OutboxWriter outbox;
    private final Clock clock;
    private final Counter logged;

    public ActivityService(ActivityEventRepository activities, ActivityTypeRefRepository types,
                           TeamGoalRefRepository goals, ProjectionService projections, IdempotencyStore idempotency,
                           OutboxWriter outbox, Clock clock, MeterRegistry meters) {
        this.activities = activities;
        this.types = types;
        this.goals = goals;
        this.projections = projections;
        this.idempotency = idempotency;
        this.outbox = outbox;
        this.clock = clock;
        this.logged = meters.counter("activities_logged_total");
    }

    /**
     * Logs an activity exactly once per {@code Idempotency-Key}: a retry with the same key and body
     * returns the original response; the same key with a different body is rejected with 422.
     */
    public IdempotentResult<ActivityView> log(LogActivity cmd, String idempotencyKey) {
        TeamPulsePrincipal me = CurrentUser.require();
        return idempotency.execute(IDEMPOTENCY_SCOPE, me.employeeId(), idempotencyKey, cmd, ActivityView.class,
                HttpStatus.CREATED.value(), () -> doLog(cmd, me));
    }

    private ActivityView doLog(LogActivity cmd, TeamPulsePrincipal me) {
        if ((cmd.habitId() == null) == (cmd.teamGoalId() == null)) {
            throw new InvalidRequestException("habitId", "Exactly one of habitId or teamGoalId is required");
        }
        Instant now = clock.instant();
        ActivityRules.validateOccurredAt(cmd.occurredAt(), now);
        LocalDate localDate = ActivityRules.localDate(cmd.occurredAt(), me.timezone());

        ActivityTypeRef type = types.findByCode(cmd.activityType()).filter(ActivityTypeRef::isActive)
                .orElseThrow(() -> new InvalidRequestException("activityType", "Unknown activity type " + cmd.activityType()));
        if (!type.getUnit().equals(cmd.unit())) {
            throw new InvalidRequestException("unit", "unit must be " + type.getUnit() + " for " + type.getCode());
        }
        Target target = cmd.habitId() != null ? habitTarget(cmd, me, type) : goalTarget(cmd, me, type, localDate);

        BigDecimal alreadyToday = activities.sumForDay(me.employeeId(), type.getCode(), localDate);
        ActivityRules.validateQuantity(cmd.quantity(), type.getMaxPerEvent(), alreadyToday, type.getMaxPerDay());

        // Flushed so the view carries recordedAt (set at insert), which starts the retraction window
        ActivityEvent activity = activities.saveAndFlush(new ActivityEvent(new ActivityFacts(me.employeeId(), cmd.habitId(),
                cmd.teamGoalId(), type.getCode(), type.isSensitive(), cmd.quantity(), type.getUnit(), cmd.occurredAt(),
                localDate, me.timezone().getId(), me.homePath(), target.value(), target.period(),
                cmd.source() == null ? ActivitySource.MANUAL : cmd.source())));
        outbox.append(completed(activity));
        logged.increment();
        return ActivityView.of(activity);
    }

    /** The owner's habit; another employee's habit answers 404 (rule P1). */
    private Target habitTarget(LogActivity cmd, TeamPulsePrincipal me, ActivityTypeRef type) {
        HabitRef habit = projections.habit(cmd.habitId(), me.orgId())
                .filter(h -> h.getOwnerId().equals(me.employeeId()))
                .orElseThrow(() -> ResourceNotFoundException.of("Habit", cmd.habitId()));
        if (!habit.isActive()) {
            throw new ConflictException("Habit " + cmd.habitId() + " is not active");
        }
        if (!habit.getActivityType().equals(type.getCode())) {
            throw new InvalidRequestException("activityType", "The habit tracks " + habit.getActivityType());
        }
        return new Target(habit.getTargetValue(), habit.getPeriod());
    }

    /** A team goal of the caller's home path, open on the activity's day; otherwise 404. */
    private Target goalTarget(LogActivity cmd, TeamPulsePrincipal me, ActivityTypeRef type, LocalDate day) {
        TeamGoalRef goal = goals.findById(cmd.teamGoalId())
                .filter(g -> me.isHomedUnder(g.getNodePath()))
                .orElseThrow(() -> ResourceNotFoundException.of("TeamGoal", cmd.teamGoalId()));
        if (!goal.acceptsActivityOn(day)) {
            throw new InvalidRequestException("occurredAt", "The team goal is not open on " + day);
        }
        if (!goal.getActivityType().equals(type.getCode())) {
            throw new InvalidRequestException("activityType", "The team goal tracks " + goal.getActivityType());
        }
        return new Target(goal.getTargetValue(), goal.getPeriod());
    }

    /** Retracts the caller's own activity within 24 h; retracting twice is a no-op (P3.6). */
    public void retract(UUID activityId) {
        UUID me = CurrentUser.require().employeeId();
        ActivityEvent activity = activities.findByIdAndEmployeeId(activityId, me)
                .orElseThrow(() -> ResourceNotFoundException.of("Activity", activityId));
        if (activity.retract(clock.instant())) {
            activities.flush();
            outbox.append(retracted(activity));
        }
    }

    /** The caller's activity history with the uniform filters. */
    @Transactional(readOnly = true)
    public CursorPage<ActivityView> history(DateRange range, List<String> activityTypes, PageQuery page) {
        UUID me = CurrentUser.require().employeeId();
        Specification<ActivityEvent> filter = (root, query, cb) -> cb.equal(root.get("employeeId"), me);
        if (range.from() != null) {
            filter = filter.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("localDate"), range.from()));
        }
        if (range.to() != null) {
            filter = filter.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("localDate"), range.to()));
        }
        if (activityTypes != null && !activityTypes.isEmpty()) {
            filter = filter.and((root, query, cb) -> root.get("activityType").in(activityTypes));
        }
        return KeysetPaging.page(activities, filter, page, ActivityView::of);
    }

    private static ActivityCompleted completed(ActivityEvent a) {
        return new ActivityCompleted(a.getId(), a.getEmployeeId(), a.getHabitId(), a.getTeamGoalId(),
                a.getActivityType(), a.isSensitive(), a.getQuantity(), a.getUnit(), a.getLocalDate(), a.getTimezone(),
                a.getOrgPath(), target(a));
    }

    private static ActivityRetracted retracted(ActivityEvent a) {
        return new ActivityRetracted(a.getId(), a.getEmployeeId(), a.getHabitId(), a.getTeamGoalId(),
                a.getActivityType(), a.isSensitive(), a.getQuantity(), a.getUnit(), a.getLocalDate(), a.getTimezone(),
                a.getOrgPath(), target(a));
    }

    private static HabitTarget target(ActivityEvent a) {
        return a.getTargetValue() == null ? null : new HabitTarget(a.getTargetValue(), a.getTargetPeriod());
    }

    private record Target(BigDecimal value, String period) {
    }

    /** Request to log an activity (exactly one of habitId / teamGoalId). */
    public record LogActivity(UUID habitId, UUID teamGoalId, String activityType, BigDecimal quantity, String unit,
                              Instant occurredAt, ActivitySource source) {
    }

    /** API view of an activity. */
    public record ActivityView(UUID id, UUID habitId, UUID teamGoalId, String activityType, BigDecimal quantity,
                               String unit, Instant occurredAt, LocalDate localDate, ActivityStatus status,
                               Instant recordedAt) {
        /** {@code recordedAt} starts the 24-hour retraction window (not {@code occurredAt}: entries may be backdated). */
        static ActivityView of(ActivityEvent a) {
            return new ActivityView(a.getId(), a.getHabitId(), a.getTeamGoalId(), a.getActivityType(), a.getQuantity(),
                    a.getUnit(), a.getOccurredAt(), a.getLocalDate(), a.getStatus(), a.getCreatedAt());
        }
    }
}
