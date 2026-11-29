package com.teampulse.challenge.progress;

import com.teampulse.challenge.infrastructure.table.ChallengeKeys;
import com.teampulse.challenge.progress.ScoringRules.ChallengeRules;
import com.teampulse.events.ChallengeEvents.ChallengeJoined;
import com.teampulse.events.ChallengeEvents.ChallengeSnapshot;
import com.teampulse.lambda.DynamoAttributes;
import com.teampulse.lambda.DynamoIdempotency;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.Delete;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.Update;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * DynamoDB adapter of challenge-progress over {@code tp-challenge} (key schema in {@link ChallengeKeys}).
 * Every state change is one {@code TransactWriteItems} that includes the idempotency marker, so a
 * redelivered event can never double count (P4.3: "duplicates never double count").
 */
public class ProgressTable {

    /** Daily-cap items are personal; their TTL keeps them inside the 30-day erasure window. */
    static final Duration DAILY_TTL = Duration.ofDays(30);
    /** Award records only need to outlive the 24 h retraction window. */
    static final Duration AWARD_TTL = Duration.ofDays(3);

    private final DynamoDbClient dynamo;
    private final String table;
    private final Clock clock;

    public ProgressTable(DynamoDbClient dynamo, String table, Clock clock) {
        this.dynamo = dynamo;
        this.table = table;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ challenge projection

    /** Stores the challenge projection unless a newer version is already stored. */
    public void putChallenge(ChallengeSnapshot c) {
        Map<String, AttributeValue> item = new HashMap<>(ChallengeKeys.challengeMeta(c.challengeId()));
        item.put("status", s(c.status()));
        item.put("startDate", s(c.startDate().toString()));
        item.put("endDate", s(c.endDate().toString()));
        item.put("metric", s(c.metric()));
        item.put("teamLevel", s(c.teamLevel()));
        item.put("activityTypes", AttributeValue.fromSs(c.activityTypes()));
        item.put("minTeamSize", DynamoAttributes.n(c.minTeamSize()));
        item.put("version", DynamoAttributes.n(c.version()));
        if (c.dailyCap() != null) {
            item.put("dailyCap", DynamoAttributes.n(c.dailyCap()));
        }
        if (c.goalValue() != null) {
            item.put("goalValue", DynamoAttributes.n(c.goalValue()));
        }
        try {
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(item)
                    .conditionExpression("attribute_not_exists(PK) OR #v <= :v")
                    .expressionAttributeNames(Map.of("#v", "version"))
                    .expressionAttributeValues(Map.of(":v", DynamoAttributes.n(c.version())))
                    .build());
        } catch (ConditionalCheckFailedException stale) {
            // A newer version is already projected; ignoring the older snapshot is correct.
        }
    }

    public Optional<ChallengeRules> challengeRules(UUID challengeId) {
        Map<String, AttributeValue> item = get(ChallengeKeys.challengeMeta(challengeId));
        if (item.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ChallengeRules(DynamoAttributes.string(item, "status"),
                LocalDate.parse(DynamoAttributes.string(item, "startDate")),
                LocalDate.parse(DynamoAttributes.string(item, "endDate")),
                DynamoAttributes.string(item, "metric"),
                item.containsKey("dailyCap") ? DynamoAttributes.decimal(item, "dailyCap") : null,
                item.containsKey("goalValue") ? DynamoAttributes.decimal(item, "goalValue") : null,
                item.containsKey("activityTypes") ? item.get("activityTypes").ss() : List.of()));
    }

    // ------------------------------------------------------------------ enrollments

    /** A participant's enrollment projection. */
    public record EnrollmentRef(UUID challengeId, UUID teamNodeId, boolean optIn) {
    }

    public List<EnrollmentRef> enrollmentsOf(UUID employeeId) {
        List<EnrollmentRef> result = new ArrayList<>();
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk AND begins_with(SK, :prefix)")
                        .expressionAttributeValues(Map.of(":pk", s(ChallengeKeys.employeePk(employeeId)),
                                ":prefix", s(ChallengeKeys.ENROLL_PREFIX)))
                        .build())
                .items().forEach(item -> result.add(new EnrollmentRef(
                        UUID.fromString(DynamoAttributes.string(item, "SK").substring(ChallengeKeys.ENROLL_PREFIX.length())),
                        UUID.fromString(DynamoAttributes.string(item, "teamNodeId")),
                        DynamoAttributes.bool(item, "optIn"))));
        return result;
    }

    /**
     * Applies {@code ChallengeJoined} as an upsert: a first join adds the member to the team; a repeated
     * join (alias / opt-in change) only updates visibility.
     *
     * @return {@code false} for a duplicate delivery
     */
    public boolean join(UUID eventId, ChallengeJoined j) {
        Map<String, AttributeValue> enrollment = new HashMap<>(ChallengeKeys.enrollment(j.employeeId(), j.challengeId()));
        enrollment.put("teamNodeId", s(j.teamNodeId().toString()));
        enrollment.put("optIn", AttributeValue.fromBool(j.leaderboardOptIn()));
        enrollment.put("timezone", s(j.timezone()));
        List<TransactWriteItem> items = List.of(
                DynamoIdempotency.marker(table, eventId, "join#" + j.challengeId(), clock),
                TransactWriteItem.builder().put(Put.builder().tableName(table).item(enrollment)
                        .conditionExpression("attribute_not_exists(PK)").build()).build(),
                TransactWriteItem.builder().update(Update.builder().tableName(table)
                        .key(ChallengeKeys.team(j.challengeId(), j.teamNodeId()))
                        .updateExpression("ADD members :one SET nodePath = :path")
                        .expressionAttributeValues(Map.of(":one", DynamoAttributes.n(1), ":path", s(j.teamNodePath())))
                        .build()).build(),
                TransactWriteItem.builder().update(individualVisibility(j)).build());
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(items).build());
            return true;
        } catch (TransactionCanceledException ex) {
            if (DynamoIdempotency.isDuplicate(ex, 0)) {
                return false;
            }
            if (failedAt(ex, 1)) {
                // Already enrolled: this is a visibility change, not a new member.
                dynamo.putItem(PutItemRequest.builder().tableName(table).item(enrollment).build());
                Update visibility = individualVisibility(j);
                dynamo.updateItem(UpdateItemRequest.builder().tableName(table).key(visibility.key())
                        .updateExpression(visibility.updateExpression())
                        .expressionAttributeValues(visibility.expressionAttributeValues())
                        .build());
                return true;
            }
            throw ex;
        }
    }

    /** Applies {@code ChallengeLeft}; leaving twice is a no-op. */
    public void leave(UUID eventId, UUID challengeId, UUID employeeId, UUID teamNodeId) {
        List<TransactWriteItem> items = List.of(
                DynamoIdempotency.marker(table, eventId, "leave#" + challengeId, clock),
                TransactWriteItem.builder().delete(Delete.builder().tableName(table)
                        .key(ChallengeKeys.enrollment(employeeId, challengeId))
                        .conditionExpression("attribute_exists(PK)").build()).build(),
                TransactWriteItem.builder().update(Update.builder().tableName(table)
                        .key(ChallengeKeys.team(challengeId, teamNodeId))
                        .updateExpression("ADD members :minusOne")
                        .expressionAttributeValues(Map.of(":minusOne", DynamoAttributes.n(-1)))
                        .build()).build(),
                TransactWriteItem.builder().update(Update.builder().tableName(table)
                        .key(ChallengeKeys.individual(challengeId, employeeId))
                        .updateExpression("REMOVE GSI1PK, GSI1SK")
                        .build()).build());
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(items).build());
        } catch (TransactionCanceledException ex) {
            if (!DynamoIdempotency.isDuplicate(ex, 0) && !failedAt(ex, 1)) {
                throw ex;
            }
        }
    }

    // ------------------------------------------------------------------ scoring

    /** Points the participant already scored in the challenge on {@code day}. */
    public BigDecimal dayPoints(UUID challengeId, UUID employeeId, LocalDate day) {
        return DynamoAttributes.decimal(get(ChallengeKeys.daily(challengeId, employeeId, day)), "points");
    }

    /** {@code true} if the participant has scored at least once in the challenge. */
    public boolean hasBeenActive(UUID challengeId, UUID employeeId) {
        return get(ChallengeKeys.individual(challengeId, employeeId)).containsKey("firstActiveAt");
    }

    /** All inputs of one scoring write. */
    public record Score(UUID eventId, UUID activityId, UUID challengeId, UUID employeeId, UUID teamNodeId,
                        LocalDate day, BigDecimal points, BigDecimal expectedDayPoints, boolean firstActivity,
                        boolean optIn) {
    }

    /**
     * Applies a score atomically: marker + daily-cap counter (optimistic on its previous value) + individual
     * total + team total + award record (for later retraction).
     *
     * @return {@code false} for a duplicate delivery
     */
    public boolean score(Score sc) {
        String now = clock.instant().toString();
        long dailyTtl = clock.instant().plus(DAILY_TTL).getEpochSecond();
        long awardTtl = clock.instant().plus(AWARD_TTL).getEpochSecond();

        Map<String, AttributeValue> dayValues = new HashMap<>(Map.of(":p", DynamoAttributes.n(sc.points()),
                ":zero", DynamoAttributes.n(0), ":ttl", DynamoAttributes.n(dailyTtl), ":expected", DynamoAttributes.n(sc.expectedDayPoints())));
        Update daily = Update.builder().tableName(table).key(ChallengeKeys.daily(sc.challengeId(), sc.employeeId(), sc.day()))
                .updateExpression("SET points = if_not_exists(points, :zero) + :p, #ttl = :ttl")
                .conditionExpression("attribute_not_exists(points) OR points = :expected")
                .expressionAttributeNames(Map.of("#ttl", "ttl"))
                .expressionAttributeValues(dayValues).build();

        String individualSet = "SET points = if_not_exists(points, :zero) + :p, firstActiveAt = if_not_exists(firstActiveAt, :now)"
                + (sc.optIn() ? ", GSI1SK = if_not_exists(points, :zero) + :p" : "");
        Update individual = Update.builder().tableName(table).key(ChallengeKeys.individual(sc.challengeId(), sc.employeeId()))
                .updateExpression(individualSet)
                .conditionExpression(sc.firstActivity() ? "attribute_not_exists(firstActiveAt)" : "attribute_exists(firstActiveAt)")
                .expressionAttributeValues(Map.of(":p", DynamoAttributes.n(sc.points()), ":zero", DynamoAttributes.n(0),
                        ":now", s(now)))
                .build();

        Update team = Update.builder().tableName(table).key(ChallengeKeys.team(sc.challengeId(), sc.teamNodeId()))
                .updateExpression("ADD points :p" + (sc.firstActivity() ? ", activeMembers :one" : "") + " SET scoreReachedAt = :now")
                .expressionAttributeValues(sc.firstActivity()
                        ? Map.of(":p", DynamoAttributes.n(sc.points()), ":one", DynamoAttributes.n(1), ":now", s(now))
                        : Map.of(":p", DynamoAttributes.n(sc.points()), ":now", s(now)))
                .build();

        Map<String, AttributeValue> award = new HashMap<>(ChallengeKeys.award(sc.activityId(), sc.challengeId()));
        award.put("points", DynamoAttributes.n(sc.points()));
        award.put("employeeId", s(sc.employeeId().toString()));
        award.put("teamNodeId", s(sc.teamNodeId().toString()));
        award.put("day", s(sc.day().toString()));
        award.put("optIn", AttributeValue.fromBool(sc.optIn()));
        award.put("ttl", DynamoAttributes.n(awardTtl));

        List<TransactWriteItem> items = List.of(
                DynamoIdempotency.marker(table, sc.eventId(), "progress#" + sc.challengeId(), clock),
                TransactWriteItem.builder().update(daily).build(),
                TransactWriteItem.builder().update(individual).build(),
                TransactWriteItem.builder().update(team).build(),
                TransactWriteItem.builder().put(Put.builder().tableName(table).item(award).build()).build());
        return commit(items);
    }

    /** One award recorded for an activity, used to compensate a retraction exactly. */
    public record Award(UUID challengeId, UUID employeeId, UUID teamNodeId, LocalDate day, BigDecimal points, boolean optIn) {
    }

    public List<Award> awardsFor(UUID activityId) {
        List<Award> awards = new ArrayList<>();
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk")
                        .expressionAttributeValues(Map.of(":pk", s(ChallengeKeys.awardPk(activityId))))
                        .build())
                .items().forEach(item -> awards.add(new Award(
                        UUID.fromString(DynamoAttributes.string(item, "SK")),
                        UUID.fromString(DynamoAttributes.string(item, "employeeId")),
                        UUID.fromString(DynamoAttributes.string(item, "teamNodeId")),
                        LocalDate.parse(DynamoAttributes.string(item, "day")),
                        DynamoAttributes.decimal(item, "points"),
                        DynamoAttributes.bool(item, "optIn"))));
        return awards;
    }

    /** Reverses one award atomically and removes its record. */
    public boolean compensate(UUID eventId, UUID activityId, Award a) {
        Map<String, AttributeValue> minus = Map.of(":m", DynamoAttributes.n(a.points().negate()));
        List<TransactWriteItem> items = List.of(
                DynamoIdempotency.marker(table, eventId, "retract#" + a.challengeId(), clock),
                TransactWriteItem.builder().update(Update.builder().tableName(table)
                        .key(ChallengeKeys.daily(a.challengeId(), a.employeeId(), a.day()))
                        .updateExpression("ADD points :m").expressionAttributeValues(minus).build()).build(),
                TransactWriteItem.builder().update(Update.builder().tableName(table)
                        .key(ChallengeKeys.individual(a.challengeId(), a.employeeId()))
                        .updateExpression(a.optIn() ? "SET points = points + :m, GSI1SK = points + :m" : "SET points = points + :m")
                        .expressionAttributeValues(minus).build()).build(),
                TransactWriteItem.builder().update(Update.builder().tableName(table)
                        .key(ChallengeKeys.team(a.challengeId(), a.teamNodeId()))
                        .updateExpression("ADD points :m").expressionAttributeValues(minus).build()).build(),
                TransactWriteItem.builder().delete(Delete.builder().tableName(table)
                        .key(ChallengeKeys.award(activityId, a.challengeId())).build()).build());
        return commit(items);
    }

    // ------------------------------------------------------------------ reads for emitted events

    /** Current totals for {@code ChallengeProgressUpdated}. */
    public record Totals(BigDecimal individualPoints, BigDecimal teamPoints, int teamMembers) {
    }

    public Totals totals(UUID challengeId, UUID employeeId, UUID teamNodeId) {
        Map<String, AttributeValue> individual = get(ChallengeKeys.individual(challengeId, employeeId));
        Map<String, AttributeValue> team = get(ChallengeKeys.team(challengeId, teamNodeId));
        return new Totals(DynamoAttributes.decimal(individual, "points"), DynamoAttributes.decimal(team, "points"),
                DynamoAttributes.decimal(team, "members").intValue());
    }

    // ------------------------------------------------------------------ erasure

    /** Deletes the employee's enrollment projections and individual totals; team aggregates stay. */
    public int erase(UUID employeeId) {
        List<EnrollmentRef> enrollments = enrollmentsOf(employeeId);
        for (EnrollmentRef e : enrollments) {
            dynamo.deleteItem(DeleteItemRequest.builder().tableName(table).key(ChallengeKeys.individual(e.challengeId(), employeeId)).build());
            dynamo.deleteItem(DeleteItemRequest.builder().tableName(table).key(ChallengeKeys.enrollment(employeeId, e.challengeId())).build());
        }
        return enrollments.size();
    }

    // ------------------------------------------------------------------ helpers

    private Update individualVisibility(ChallengeJoined j) {
        Map<String, AttributeValue> values = new HashMap<>(Map.of(":zero", DynamoAttributes.n(0)));
        String expression;
        if (j.leaderboardOptIn()) {
            values.put(":alias", s(j.alias()));
            values.put(":board", s(ChallengeKeys.individualBoardPk(j.challengeId())));
            expression = "SET points = if_not_exists(points, :zero), alias = :alias, GSI1PK = :board, "
                    + "GSI1SK = if_not_exists(points, :zero)";
        } else {
            expression = "SET points = if_not_exists(points, :zero) REMOVE alias, GSI1PK, GSI1SK";
        }
        return Update.builder().tableName(table).key(ChallengeKeys.individual(j.challengeId(), j.employeeId()))
                .updateExpression(expression).expressionAttributeValues(values).build();
    }

    /** @return {@code false} if the marker shows the change was already applied */
    private boolean commit(List<TransactWriteItem> items) {
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(items).build());
            return true;
        } catch (TransactionCanceledException ex) {
            if (DynamoIdempotency.isDuplicate(ex, 0)) {
                return false;
            }
            throw ex; // concurrent update of a counter: SQS redelivers and the event is re-scored
        }
    }

    private static boolean failedAt(TransactionCanceledException ex, int index) {
        List<CancellationReason> reasons = ex.cancellationReasons();
        return reasons != null && reasons.size() > index && "ConditionalCheckFailed".equals(reasons.get(index).code());
    }

    private Map<String, AttributeValue> get(Map<String, AttributeValue> key) {
        Map<String, AttributeValue> item = dynamo.getItem(GetItemRequest.builder().tableName(table).key(key)
                .consistentRead(true).build()).item();
        return item == null ? Map.of() : item;
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }
}
