package com.teampulse.insight.aggregator;

import com.teampulse.events.ChallengeEvents.BadgeAwarded;
import com.teampulse.events.EventTypes;
import com.teampulse.events.HabitEvents.TeamGoalArchived;
import com.teampulse.events.HabitEvents.TeamGoalCreated;
import com.teampulse.events.HabitEvents.TeamGoalUpdated;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.events.IdentityEvents.OrgNodeArchived;
import com.teampulse.events.IdentityEvents.OrgNodeCreated;
import com.teampulse.events.IdentityEvents.OrgNodeMoved;
import com.teampulse.events.IdentityEvents.OrgNodeUpdated;
import com.teampulse.events.TrackingEvents.ActivityCompleted;
import com.teampulse.events.TrackingEvents.ActivityRetracted;
import com.teampulse.events.codec.EventCodec;
import com.teampulse.events.codec.InboundEvent;
import com.teampulse.insight.aggregator.RollupPlan.Target;
import com.teampulse.lambda.AwsClients;
import com.teampulse.lambda.EventEmitter;
import com.teampulse.lambda.LambdaEnvironment;
import com.teampulse.lambda.SqsEventBatchHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@code insight-aggregator} (case-study step ⑥, P5.1): personal daily items, k-anonymity-ready rollups for
 * every ancestor node, team-goal rollups, the node directory used for scope checks, and erasure.
 *
 * <p>Retractions subtract sums and events; distinct-participant counts are not decremented (a person who
 * retracted their only activity still counted as "active" that period). This errs on the side of
 * <em>more</em> suppression never less, because a cell can only gain participants.
 */
public class InsightAggregatorHandler extends SqsEventBatchHandler {

    static final String SERVICE_NAME = "insight-aggregator";
    /** Badges are counted per node like an activity type (no quantity). */
    static final String BADGE_TYPE = "BADGE";
    private static final Logger log = LoggerFactory.getLogger(InsightAggregatorHandler.class);

    private static final Set<String> TYPES = Set.of(
            v1(EventTypes.ACTIVITY_COMPLETED), v1(EventTypes.ACTIVITY_RETRACTED), v1(EventTypes.BADGE_AWARDED),
            v1(EventTypes.ORG_NODE_CREATED), v1(EventTypes.ORG_NODE_UPDATED), v1(EventTypes.ORG_NODE_MOVED),
            v1(EventTypes.ORG_NODE_ARCHIVED), v1(EventTypes.TEAM_GOAL_CREATED), v1(EventTypes.TEAM_GOAL_UPDATED),
            v1(EventTypes.TEAM_GOAL_ARCHIVED), v1(EventTypes.EMPLOYEE_OFFBOARDED));

    private final InsightTable insights;
    private final Supplier<ParticipantHasher> hasher;
    private final EventEmitter emitter;
    private final Clock clock;

    public InsightAggregatorHandler() {
        this(LambdaEnvironment.system(), Clock.systemUTC());
    }

    private InsightAggregatorHandler(LambdaEnvironment env, Clock clock) {
        this(new EventCodec(EventCodec.defaultMapper()),
                new InsightTable(AwsClients.dynamoDb(env), env.require("TP_INSIGHTS_TABLE"), clock),
                ParticipantHasher.lazilyFrom(env),
                new EventEmitter(AwsClients.eventBridge(env), new EventCodec(EventCodec.defaultMapper()),
                        env.getOrDefault("TP_EVENT_BUS", "teampulse-bus"), EventTypes.SOURCE_INSIGHT,
                        SERVICE_NAME + "@" + env.getOrDefault("TP_VERSION", "dev"), clock),
                clock);
    }

    InsightAggregatorHandler(EventCodec codec, InsightTable insights, Supplier<ParticipantHasher> hasher,
                             EventEmitter emitter, Clock clock) {
        super(codec);
        this.insights = insights;
        this.hasher = hasher;
        this.emitter = emitter;
        this.clock = clock;
    }

    @Override
    protected Set<String> handledTypes() {
        return TYPES;
    }

    @Override
    protected void process(InboundEvent event) {
        UUID eventId = event.envelope().eventId();
        UUID orgId = event.envelope().orgId();
        switch (event.envelope().type()) {
            case EventTypes.ACTIVITY_COMPLETED -> {
                ActivityCompleted a = codec.payload(event, ActivityCompleted.class);
                apply(eventId, a.employeeId(), a.activityType(), a.sensitive(), a.quantity(), a.localDate(), a.orgPath(),
                        a.teamGoalId(), 1);
            }
            case EventTypes.ACTIVITY_RETRACTED -> {
                ActivityRetracted a = codec.payload(event, ActivityRetracted.class);
                apply(eventId, a.employeeId(), a.activityType(), a.sensitive(), a.quantity(), a.localDate(), a.orgPath(),
                        a.teamGoalId(), -1);
            }
            case EventTypes.BADGE_AWARDED -> {
                BadgeAwarded b = codec.payload(event, BadgeAwarded.class);
                LocalDate day = LocalDate.ofInstant(b.awardedAt() == null ? clock.instant() : b.awardedAt(), ZoneOffset.UTC);
                apply(eventId, b.employeeId(), BADGE_TYPE, false, BigDecimal.ONE, day, b.orgPath(), null, 1);
            }
            case EventTypes.ORG_NODE_CREATED -> {
                OrgNodeCreated n = codec.payload(event, OrgNodeCreated.class);
                insights.putNode(orgId, n.nodeId(), n.nodeType(), n.name(), n.path(), "ACTIVE");
            }
            case EventTypes.ORG_NODE_UPDATED -> {
                OrgNodeUpdated n = codec.payload(event, OrgNodeUpdated.class);
                insights.putNode(orgId, n.nodeId(), n.nodeType(), n.name(), n.path(), n.status());
            }
            case EventTypes.ORG_NODE_MOVED -> {
                OrgNodeMoved n = codec.payload(event, OrgNodeMoved.class);
                insights.moveNode(n.nodeId(), n.oldPath(), n.newPath());
            }
            case EventTypes.ORG_NODE_ARCHIVED -> {
                OrgNodeArchived n = codec.payload(event, OrgNodeArchived.class);
                insights.archiveNode(n.nodeId(), n.path());
            }
            case EventTypes.TEAM_GOAL_CREATED -> insights.putGoal(codec.payload(event, TeamGoalCreated.class).goal());
            case EventTypes.TEAM_GOAL_UPDATED -> insights.putGoal(codec.payload(event, TeamGoalUpdated.class).goal());
            case EventTypes.TEAM_GOAL_ARCHIVED -> insights.putGoal(codec.payload(event, TeamGoalArchived.class).goal());
            case EventTypes.EMPLOYEE_OFFBOARDED -> {
                EmployeeOffboarded o = codec.payload(event, EmployeeOffboarded.class);
                int erased = insights.erase(o.employeeId());
                emitter.emit(event.envelope(), List.of(new ErasureCompleted(o.employeeId(), SERVICE_NAME)));
                log.info("Erased {} personal insight items of an offboarded employee", erased);
            }
            default -> log.debug("Ignoring {}", event.detailType());
        }
    }

    private void apply(UUID eventId, UUID employeeId, String type, boolean sensitive, BigDecimal quantity,
                       LocalDate day, String orgPath, UUID teamGoalId, int sign) {
        List<Target> targets = RollupPlan.targets(orgPath, sensitive, type, day);
        insights.addActivity(eventId, employeeId, day, type, quantity, sign, targets);
        String participant = hasher.get().hash(employeeId);
        if (sign > 0) {
            // Runs on duplicates too: a crash between the two steps must not lose participant counts.
            insights.countParticipant(targets, participant);
        }
        if (teamGoalId != null && !sensitive) {
            insights.addToGoal(eventId, teamGoalId, day, quantity, sign, participant);
        }
    }

    private static String v1(String name) {
        return EventTypes.detailType(name, 1);
    }
}
