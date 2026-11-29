package com.teampulse.challenge.badges;

import com.teampulse.challenge.badges.BadgeTable.AwardOutcome;
import com.teampulse.challenge.badges.BadgeTable.RuleSnapshot;
import com.teampulse.events.ChallengeEvents.BadgeAwarded;
import com.teampulse.events.ChallengeEvents.BadgeRule;
import com.teampulse.events.ChallengeEvents.BadgeRulesPublished;
import com.teampulse.events.ChallengeEvents.ChallengeCompleted;
import com.teampulse.events.ChallengeEvents.ChallengeProgressUpdated;
import com.teampulse.events.EventTypes;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.events.TrackingEvents.ActivityCompleted;
import com.teampulse.events.TrackingEvents.StreakUpdated;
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
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * {@code badge-evaluator} (case-study step ⑤, P4.5): evaluates the organization's published rule
 * snapshot against streaks, activities, challenge progress and close-outs, and awards each badge
 * exactly once.
 */
public class BadgeEvaluatorHandler extends SqsEventBatchHandler {

    static final String SERVICE_NAME = "badge-evaluator";
    private static final Logger log = LoggerFactory.getLogger(BadgeEvaluatorHandler.class);

    private static final Set<String> TYPES = Set.of(
            v1(EventTypes.BADGE_RULES_PUBLISHED), v1(EventTypes.STREAK_UPDATED), v1(EventTypes.ACTIVITY_COMPLETED),
            v1(EventTypes.CHALLENGE_PROGRESS_UPDATED), v1(EventTypes.CHALLENGE_COMPLETED),
            v1(EventTypes.EMPLOYEE_OFFBOARDED));

    private final BadgeTable badges;
    private final EventEmitter emitter;
    private final Clock clock;

    public BadgeEvaluatorHandler() {
        this(LambdaEnvironment.system(), Clock.systemUTC());
    }

    private BadgeEvaluatorHandler(LambdaEnvironment env, Clock clock) {
        this(new EventCodec(EventCodec.defaultMapper()),
                new BadgeTable(AwsClients.dynamoDb(env), env.require("TP_CHALLENGE_TABLE"), EventCodec.defaultMapper(), clock),
                new EventEmitter(AwsClients.eventBridge(env), new EventCodec(EventCodec.defaultMapper()),
                        env.getOrDefault("TP_EVENT_BUS", "teampulse-bus"), EventTypes.SOURCE_CHALLENGE,
                        SERVICE_NAME + "@" + env.getOrDefault("TP_VERSION", "dev"), clock),
                clock);
    }

    BadgeEvaluatorHandler(EventCodec codec, BadgeTable badges, EventEmitter emitter, Clock clock) {
        super(codec);
        this.badges = badges;
        this.emitter = emitter;
        this.clock = clock;
    }

    @Override
    protected Set<String> handledTypes() {
        return TYPES;
    }

    @Override
    protected void process(InboundEvent event) {
        UUID orgId = event.envelope().orgId();
        switch (event.envelope().type()) {
            case EventTypes.BADGE_RULES_PUBLISHED -> badges.putRules(codec.payload(event, BadgeRulesPublished.class));
            case EventTypes.STREAK_UPDATED -> {
                StreakUpdated s = codec.payload(event, StreakUpdated.class);
                RuleSnapshot rules = badges.rules(orgId);
                award(event, s.employeeId(), BadgeRules.forStreak(rules.rules(), s.current()), rules.version(), s.orgPath());
            }
            case EventTypes.ACTIVITY_COMPLETED -> onActivity(event, codec.payload(event, ActivityCompleted.class), orgId);
            case EventTypes.CHALLENGE_PROGRESS_UPDATED -> {
                ChallengeProgressUpdated p = codec.payload(event, ChallengeProgressUpdated.class);
                RuleSnapshot rules = badges.rules(orgId);
                award(event, p.employeeId(), BadgeRules.forChallengeProgress(rules.rules(), p.progressPct()),
                        rules.version(), null);
            }
            case EventTypes.CHALLENGE_COMPLETED -> {
                ChallengeCompleted c = codec.payload(event, ChallengeCompleted.class);
                RuleSnapshot rules = badges.rules(orgId);
                List<BadgeRule> podium = BadgeRules.forPodium(rules.rules());
                c.podiumMemberIds().forEach(member -> award(event, member, podium, rules.version(), null));
            }
            case EventTypes.EMPLOYEE_OFFBOARDED -> {
                EmployeeOffboarded o = codec.payload(event, EmployeeOffboarded.class);
                int erased = badges.erase(o.employeeId());
                emitter.emit(event.envelope(), List.of(new ErasureCompleted(o.employeeId(), SERVICE_NAME)));
                log.info("Erased {} badge items of an offboarded employee", erased);
            }
            default -> log.debug("Ignoring {}", event.detailType());
        }
    }

    private void onActivity(InboundEvent event, ActivityCompleted a, UUID orgId) {
        RuleSnapshot rules = badges.rules(orgId);
        if (rules.rules().isEmpty()) {
            return;
        }
        award(event, a.employeeId(), BadgeRules.forFirstActivity(rules.rules(), a.activityType()), rules.version(), a.orgPath());
        BigDecimal total = badges.addToTotal(event.envelope().eventId(), a.employeeId(), a.activityType(), a.quantity());
        award(event, a.employeeId(), BadgeRules.forTotal(rules.rules(), a.activityType(), total), rules.version(), a.orgPath());
    }

    private void award(InboundEvent event, UUID employeeId, List<BadgeRule> satisfied, int ruleVersion, String orgPath) {
        for (BadgeRule rule : satisfied) {
            if (badges.award(employeeId, rule, ruleVersion) == AwardOutcome.EMIT) {
                emitter.emit(event.envelope(), List.of(new BadgeAwarded(employeeId, rule.badgeCode(), rule.name(),
                        ruleVersion, clock.instant(), orgPath == null || orgPath.isBlank() ? null : orgPath)));
                badges.markEmitted(employeeId, rule.badgeCode());
            }
        }
    }

    private static String v1(String name) {
        return EventTypes.detailType(name, 1);
    }
}
