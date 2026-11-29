package com.teampulse.tracking.streak;

import com.teampulse.events.EventEnvelope;
import com.teampulse.events.EventTypes;
import com.teampulse.events.HabitEvents.HabitUpdated;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.events.TrackingEvents.ActivityCompleted;
import com.teampulse.events.TrackingEvents.ActivityRetracted;
import com.teampulse.events.TrackingEvents.StreakMilestoneReached;
import com.teampulse.events.TrackingEvents.StreakUpdated;
import com.teampulse.events.DomainEvent;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.events.codec.InboundEvent;
import com.teampulse.lambda.AwsClients;
import com.teampulse.lambda.EventEmitter;
import com.teampulse.lambda.LambdaEnvironment;
import com.teampulse.lambda.SqsEventBatchHandler;
import com.teampulse.tracking.streak.StreakCalculator.Period;
import com.teampulse.tracking.streak.StreakCalculator.StreakState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@code streak-calculator} (case-study step ⑤, P3.4): idempotent day-sum update, then recompute the
 * streak from day items, store it and emit {@code StreakUpdated} / {@code StreakMilestoneReached}.
 *
 * <p>Clients are built once per execution environment. Nothing time- or credential-dependent is
 * captured during init, so the function is safe under SnapStart.
 */
public class StreakCalculatorHandler extends SqsEventBatchHandler {

    static final String SERVICE_NAME = "streak-calculator";
    private static final Logger log = LoggerFactory.getLogger(StreakCalculatorHandler.class);
    private static final int WINDOW_DAYS = 400;

    private static final Set<String> TYPES = Set.of(
            EventTypes.detailType(EventTypes.ACTIVITY_COMPLETED, 1),
            EventTypes.detailType(EventTypes.ACTIVITY_RETRACTED, 1),
            EventTypes.detailType(EventTypes.HABIT_UPDATED, 1),
            EventTypes.detailType(EventTypes.EMPLOYEE_OFFBOARDED, 1));

    private final StreakTable streaks;
    private final EventEmitter emitter;
    private final Clock clock;

    /** Production constructor used by the Lambda runtime. */
    public StreakCalculatorHandler() {
        this(LambdaEnvironment.system(), Clock.systemUTC());
    }

    private StreakCalculatorHandler(LambdaEnvironment env, Clock clock) {
        this(new EventCodec(EventCodec.defaultMapper()),
                new StreakTable(AwsClients.dynamoDb(env), env.require("TP_STREAKS_TABLE"), clock),
                new EventEmitter(AwsClients.eventBridge(env), new EventCodec(EventCodec.defaultMapper()),
                        env.getOrDefault("TP_EVENT_BUS", "teampulse-bus"), EventTypes.SOURCE_TRACKING,
                        SERVICE_NAME + "@" + env.getOrDefault("TP_VERSION", "dev"), clock),
                clock);
    }

    /** Test constructor. */
    StreakCalculatorHandler(EventCodec codec, StreakTable streaks, EventEmitter emitter, Clock clock) {
        super(codec);
        this.streaks = streaks;
        this.emitter = emitter;
        this.clock = clock;
    }

    @Override
    protected Set<String> handledTypes() {
        return TYPES;
    }

    @Override
    protected void process(InboundEvent event) {
        switch (event.envelope().type()) {
            case EventTypes.ACTIVITY_COMPLETED -> {
                ActivityCompleted a = codec.payload(event, ActivityCompleted.class);
                applyActivity(event, a.employeeId(), a.habitId(), a.localDate(), a.quantity(), a.timezone(),
                        a.habitTarget() == null ? null : a.habitTarget().value(),
                        a.habitTarget() == null ? null : a.habitTarget().period(), a.orgPath());
            }
            case EventTypes.ACTIVITY_RETRACTED -> {
                ActivityRetracted a = codec.payload(event, ActivityRetracted.class);
                applyActivity(event, a.employeeId(), a.habitId(), a.localDate(), a.quantity().negate(), a.timezone(),
                        a.habitTarget() == null ? null : a.habitTarget().value(),
                        a.habitTarget() == null ? null : a.habitTarget().period(), a.orgPath());
            }
            case EventTypes.HABIT_UPDATED -> onHabitUpdated(event, codec.payload(event, HabitUpdated.class));
            case EventTypes.EMPLOYEE_OFFBOARDED -> onOffboarded(event, codec.payload(event, EmployeeOffboarded.class));
            default -> log.debug("Ignoring {}", event.detailType());
        }
    }

    private void applyActivity(InboundEvent event, UUID employeeId, UUID habitId, LocalDate day, BigDecimal delta,
                               String timezone, BigDecimal target, String periodName, String orgPath) {
        if (habitId == null) {
            return; // team-goal activities do not build personal streaks
        }
        boolean applied = streaks.addToDay(event.envelope().eventId(), employeeId, habitId, day, delta, target);
        if (!applied) {
            log.debug("Duplicate activity event; re-emitting from stored state");
        }
        Period period = periodName == null ? Period.DAILY : Period.valueOf(periodName);
        recomputeAndEmit(event.envelope(), employeeId, habitId, period, target, timezone, orgPath);
    }

    /** A target or period change re-evaluates the streak with the new settings. */
    private void onHabitUpdated(InboundEvent event, HabitUpdated updated) {
        var habit = updated.habit();
        recomputeAndEmit(event.envelope(), habit.ownerId(), habit.habitId(), Period.valueOf(habit.period()),
                habit.targetValue(), habit.timezone(), null);
    }

    private void recomputeAndEmit(EventEnvelope<?> cause, UUID employeeId, UUID habitId, Period period,
                                  BigDecimal target, String timezone, String orgPath) {
        LocalDate today = LocalDate.now(clock.withZone(zoneOf(timezone)));
        LocalDate from = today.minusDays(WINDOW_DAYS);
        int[] previousCurrent = {0};

        StreakState state = streaks.saveStreak(employeeId, habitId, period, target, stored -> {
            previousCurrent[0] = stored.map(s -> s.state().current()).orElse(0);
            BigDecimal weeklyTarget = Optional.ofNullable(target).orElse(stored.map(StreakTable.StoredStreak::target).orElse(null));
            return StreakCalculator.compute(streaks.loadDays(employeeId, habitId, from), period, weeklyTarget, today);
        });

        List<DomainEvent> derived = new ArrayList<>();
        derived.add(new StreakUpdated(employeeId, habitId, state.current(), state.longest(), period.name(),
                state.lastMetPeriod(), orgPath));
        StreakCalculator.milestonesCrossed(previousCurrent[0], state.current())
                .forEach(m -> derived.add(new StreakMilestoneReached(employeeId, habitId, m)));
        emitter.emit(cause, derived);
    }

    private void onOffboarded(InboundEvent event, EmployeeOffboarded offboarded) {
        int deleted = streaks.deleteEmployee(offboarded.employeeId());
        emitter.emit(event.envelope(), List.of(new ErasureCompleted(offboarded.employeeId(), SERVICE_NAME)));
        log.info("Erased {} streak items of an offboarded employee", deleted);
    }

    private static ZoneId zoneOf(String timezone) {
        try {
            return timezone == null ? ZoneId.of("UTC") : ZoneId.of(timezone);
        } catch (java.time.DateTimeException ex) {
            return ZoneId.of("UTC");
        }
    }
}
