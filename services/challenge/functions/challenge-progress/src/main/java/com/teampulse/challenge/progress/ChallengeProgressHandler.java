package com.teampulse.challenge.progress;

import com.teampulse.challenge.progress.ProgressTable.Award;
import com.teampulse.challenge.progress.ProgressTable.EnrollmentRef;
import com.teampulse.challenge.progress.ProgressTable.Score;
import com.teampulse.challenge.progress.ProgressTable.Totals;
import com.teampulse.challenge.progress.ScoringRules.ChallengeRules;
import com.teampulse.events.ChallengeEvents.ChallengeCancelled;
import com.teampulse.events.ChallengeEvents.ChallengeCompleted;
import com.teampulse.events.ChallengeEvents.ChallengeJoined;
import com.teampulse.events.ChallengeEvents.ChallengeLeft;
import com.teampulse.events.ChallengeEvents.ChallengeProgressUpdated;
import com.teampulse.events.ChallengeEvents.ChallengePublished;
import com.teampulse.events.ChallengeEvents.ChallengeUpdated;
import com.teampulse.events.DomainEvent;
import com.teampulse.events.EventTypes;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.events.TrackingEvents.ActivityCompleted;
import com.teampulse.events.TrackingEvents.ActivityRetracted;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.events.codec.InboundEvent;
import com.teampulse.lambda.AwsClients;
import com.teampulse.lambda.EventEmitter;
import com.teampulse.lambda.LambdaEnvironment;
import com.teampulse.lambda.SqsEventBatchHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@code challenge-progress} (case-study step ⑤, P4.3): keeps challenge and enrollment projections and
 * scores {@code ActivityCompleted} into individual and team progress (compensating
 * {@code ActivityRetracted}), then emits {@code ChallengeProgressUpdated}.
 */
public class ChallengeProgressHandler extends SqsEventBatchHandler {

    static final String SERVICE_NAME = "challenge-progress";
    private static final Logger log = LoggerFactory.getLogger(ChallengeProgressHandler.class);

    private static final Set<String> TYPES = Set.of(
            v1(EventTypes.ACTIVITY_COMPLETED), v1(EventTypes.ACTIVITY_RETRACTED),
            v1(EventTypes.CHALLENGE_PUBLISHED), v1(EventTypes.CHALLENGE_UPDATED),
            v1(EventTypes.CHALLENGE_CANCELLED), v1(EventTypes.CHALLENGE_COMPLETED),
            v1(EventTypes.CHALLENGE_JOINED), v1(EventTypes.CHALLENGE_LEFT),
            v1(EventTypes.EMPLOYEE_OFFBOARDED));

    private final ProgressTable progress;
    private final EventEmitter emitter;

    public ChallengeProgressHandler() {
        this(LambdaEnvironment.system(), Clock.systemUTC());
    }

    private ChallengeProgressHandler(LambdaEnvironment env, Clock clock) {
        this(new EventCodec(EventCodec.defaultMapper()),
                new ProgressTable(AwsClients.dynamoDb(env), env.require("TP_CHALLENGE_TABLE"), clock),
                new EventEmitter(AwsClients.eventBridge(env), new EventCodec(EventCodec.defaultMapper()),
                        env.getOrDefault("TP_EVENT_BUS", "teampulse-bus"), EventTypes.SOURCE_CHALLENGE,
                        SERVICE_NAME + "@" + env.getOrDefault("TP_VERSION", "dev"), clock));
    }

    ChallengeProgressHandler(EventCodec codec, ProgressTable progress, EventEmitter emitter) {
        super(codec);
        this.progress = progress;
        this.emitter = emitter;
    }

    @Override
    protected Set<String> handledTypes() {
        return TYPES;
    }

    @Override
    protected void process(InboundEvent event) {
        UUID eventId = event.envelope().eventId();
        switch (event.envelope().type()) {
            case EventTypes.ACTIVITY_COMPLETED -> score(event, codec.payload(event, ActivityCompleted.class));
            case EventTypes.ACTIVITY_RETRACTED -> retract(event, codec.payload(event, ActivityRetracted.class));
            case EventTypes.CHALLENGE_PUBLISHED -> progress.putChallenge(codec.payload(event, ChallengePublished.class).challenge());
            case EventTypes.CHALLENGE_UPDATED -> progress.putChallenge(codec.payload(event, ChallengeUpdated.class).challenge());
            case EventTypes.CHALLENGE_CANCELLED -> progress.putChallenge(codec.payload(event, ChallengeCancelled.class).challenge());
            case EventTypes.CHALLENGE_COMPLETED -> progress.putChallenge(codec.payload(event, ChallengeCompleted.class).challenge());
            case EventTypes.CHALLENGE_JOINED -> progress.join(eventId, codec.payload(event, ChallengeJoined.class));
            case EventTypes.CHALLENGE_LEFT -> {
                ChallengeLeft left = codec.payload(event, ChallengeLeft.class);
                progress.leave(eventId, left.challengeId(), left.employeeId(), left.teamNodeId());
            }
            case EventTypes.EMPLOYEE_OFFBOARDED -> erase(event, codec.payload(event, EmployeeOffboarded.class));
            default -> log.debug("Ignoring {}", event.detailType());
        }
    }

    private void score(InboundEvent event, ActivityCompleted a) {
        if (a.sensitive()) {
            return; // sensitive activity types never reach team competitions (rule P4)
        }
        List<DomainEvent> updates = new ArrayList<>();
        for (EnrollmentRef enrollment : progress.enrollmentsOf(a.employeeId())) {
            Optional<ChallengeRules> rules = progress.challengeRules(enrollment.challengeId());
            if (rules.isEmpty() || !ScoringRules.counts(rules.get(), a.activityType(), a.localDate())) {
                continue;
            }
            ChallengeRules r = rules.get();
            BigDecimal already = progress.dayPoints(enrollment.challengeId(), a.employeeId(), a.localDate());
            BigDecimal points = ScoringRules.applyDailyCap(ScoringRules.rawPoints(r.metric(), a.quantity(), already),
                    already, r.dailyCap());
            if (points.signum() <= 0) {
                continue; // capped or not a new active day: nothing changes
            }
            boolean first = !progress.hasBeenActive(enrollment.challengeId(), a.employeeId());
            progress.score(new Score(event.envelope().eventId(), a.activityId(), enrollment.challengeId(), a.employeeId(),
                    enrollment.teamNodeId(), a.localDate(), points, already, first, enrollment.optIn()));
            updates.add(progressUpdate(enrollment.challengeId(), a.employeeId(), enrollment.teamNodeId(), r));
        }
        emitter.emit(event.envelope(), updates);
    }

    /** Reverses exactly what the retracted activity scored, in every challenge it counted for. */
    private void retract(InboundEvent event, ActivityRetracted a) {
        List<DomainEvent> updates = new ArrayList<>();
        for (Award award : progress.awardsFor(a.activityId())) {
            progress.compensate(event.envelope().eventId(), a.activityId(), award);
            progress.challengeRules(award.challengeId()).ifPresent(r ->
                    updates.add(progressUpdate(award.challengeId(), award.employeeId(), award.teamNodeId(), r)));
        }
        emitter.emit(event.envelope(), updates);
    }

    private ChallengeProgressUpdated progressUpdate(UUID challengeId, UUID employeeId, UUID teamNodeId, ChallengeRules r) {
        Totals totals = progress.totals(challengeId, employeeId, teamNodeId);
        return new ChallengeProgressUpdated(challengeId, employeeId, totals.individualPoints(),
                ScoringRules.progressPercent(totals.individualPoints(), r.goalValue()), teamNodeId, totals.teamPoints(),
                totals.teamMembers());
    }

    private void erase(InboundEvent event, EmployeeOffboarded offboarded) {
        int erased = progress.erase(offboarded.employeeId());
        emitter.emit(event.envelope(), List.of(new ErasureCompleted(offboarded.employeeId(), SERVICE_NAME)));
        log.info("Erased {} challenge participations of an offboarded employee", erased);
    }

    private static String v1(String name) {
        return EventTypes.detailType(name, 1);
    }
}
