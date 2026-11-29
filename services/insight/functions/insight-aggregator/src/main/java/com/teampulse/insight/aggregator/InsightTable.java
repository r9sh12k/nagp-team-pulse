package com.teampulse.insight.aggregator;

import com.teampulse.events.OrgPaths;
import com.teampulse.events.HabitEvents.TeamGoalSnapshot;
import com.teampulse.insight.aggregator.RollupPlan.Target;
import com.teampulse.insight.infrastructure.table.Granularity;
import com.teampulse.insight.infrastructure.table.InsightKeys;
import com.teampulse.lambda.DynamoAttributes;
import com.teampulse.lambda.DynamoIdempotency;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.Update;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DynamoDB adapter of insight-aggregator over {@code tp-insights} (key schema in {@link InsightKeys}).
 *
 * <p>Sums and event counts are updated in one transaction with the idempotency marker. Distinct
 * participants are counted per cell with a small transaction each — "put marker if absent + increment" —
 * so each person counts once per period, however many events they log and however often an event is
 * redelivered.
 */
public class InsightTable {

    static final Duration PERSONAL_TTL = Duration.ofDays(400);      // 13 months (ADR-030)
    static final Duration AGGREGATE_TTL = Duration.ofDays(3 * 366); // 3 years

    private final DynamoDbClient dynamo;
    private final String table;
    private final Clock clock;

    public InsightTable(DynamoDbClient dynamo, String table, Clock clock) {
        this.dynamo = dynamo;
        this.table = table;
        this.clock = clock;
    }

    /**
     * Adds {@code sign × quantity} and {@code sign} events to the personal item and every shared target.
     *
     * @param sign {@code 1} for ActivityCompleted, {@code -1} for ActivityRetracted
     * @return {@code false} for a duplicate delivery
     */
    public boolean addActivity(UUID eventId, UUID employeeId, LocalDate day, String type, BigDecimal quantity,
                               int sign, List<Target> targets) {
        BigDecimal signedQuantity = quantity.multiply(BigDecimal.valueOf(sign));
        List<TransactWriteItem> items = new ArrayList<>();
        items.add(DynamoIdempotency.marker(table, eventId, "AGG", clock));
        items.add(add(InsightKeys.personalDaily(employeeId, day, type), signedQuantity, sign, PERSONAL_TTL));
        for (Target t : targets) {
            items.add(add(InsightKeys.nodeRollup(t.nodeId(), t.granularity(), t.period(), t.type()), signedQuantity, sign,
                    AGGREGATE_TTL));
        }
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(items).build());
            return true;
        } catch (TransactionCanceledException ex) {
            if (DynamoIdempotency.isDuplicate(ex, 0)) {
                return false;
            }
            throw ex;
        }
    }

    /** Counts the participant once per target cell (idempotent per marker). */
    public void countParticipant(List<Target> targets, String participantHash) {
        for (Target t : targets) {
            countOnce(InsightKeys.participantMarker(t.nodeId(), t.granularity(), t.period(), t.type(), participantHash),
                    InsightKeys.nodeRollup(t.nodeId(), t.granularity(), t.period(), t.type()), markerTtl(t.granularity()));
        }
    }

    /** Team-goal daily rollup (k-anonymous progress widget, P5.3). */
    public void addToGoal(UUID eventId, UUID goalId, LocalDate day, BigDecimal quantity, int sign, String participantHash) {
        BigDecimal signed = quantity.multiply(BigDecimal.valueOf(sign));
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(
                    DynamoIdempotency.marker(table, eventId, "GOAL", clock),
                    add(InsightKeys.goalRollup(goalId, day), signed, sign, AGGREGATE_TTL)).build());
        } catch (TransactionCanceledException ex) {
            if (!DynamoIdempotency.isDuplicate(ex, 0)) {
                throw ex;
            }
        }
        if (sign > 0) {
            countOnce(InsightKeys.goalMarker(goalId, day, participantHash), InsightKeys.goalRollup(goalId, day),
                    Duration.ofDays(10));
        }
    }

    // ------------------------------------------------------------------ directories

    /** Upserts the node directory entry and the parent's children index. */
    public void putNode(UUID orgId, UUID nodeId, String nodeType, String name, String path, String status) {
        Map<String, AttributeValue> meta = new HashMap<>(InsightKeys.nodeMeta(nodeId));
        meta.put("path", AttributeValue.fromS(path));
        meta.put("name", AttributeValue.fromS(name == null ? "" : name));
        meta.put("nodeType", AttributeValue.fromS(nodeType));
        meta.put("status", AttributeValue.fromS(status));
        meta.put("orgId", AttributeValue.fromS(orgId.toString()));
        dynamo.putItem(PutItemRequest.builder().tableName(table).item(meta).build());

        List<UUID> ids = OrgPaths.nodeIds(path);
        if (ids.size() > 1) {
            Map<String, AttributeValue> child = new HashMap<>(InsightKeys.child(ids.get(ids.size() - 2), nodeId));
            child.put("name", AttributeValue.fromS(name == null ? "" : name));
            child.put("status", AttributeValue.fromS(status));
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(child).build());
        } else {
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(InsightKeys.organization(nodeId)).build());
        }
    }

    /**
     * Rewrites the stored paths of a moved node and its subtree (walking the children index) and moves
     * the node's children-index entry to its new parent. Rollups are keyed by node id and stay untouched.
     */
    public void moveNode(UUID nodeId, String oldPath, String newPath) {
        List<UUID> oldIds = OrgPaths.nodeIds(oldPath);
        List<UUID> newIds = OrgPaths.nodeIds(newPath);
        if (oldIds.size() > 1) {
            dynamo.deleteItem(DeleteItemRequest.builder().tableName(table)
                    .key(InsightKeys.child(oldIds.get(oldIds.size() - 2), nodeId)).build());
        }
        Map<String, AttributeValue> meta = get(InsightKeys.nodeMeta(nodeId));
        if (newIds.size() > 1 && !meta.isEmpty()) {
            Map<String, AttributeValue> child = new HashMap<>(InsightKeys.child(newIds.get(newIds.size() - 2), nodeId));
            child.put("name", meta.getOrDefault("name", AttributeValue.fromS("")));
            child.put("status", meta.getOrDefault("status", AttributeValue.fromS("ACTIVE")));
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(child).build());
        }
        rebaseSubtree(nodeId, oldPath, newPath);
    }

    private void rebaseSubtree(UUID nodeId, String oldPrefix, String newPrefix) {
        Map<String, AttributeValue> meta = get(InsightKeys.nodeMeta(nodeId));
        if (!meta.isEmpty()) {
            Map<String, AttributeValue> updated = new HashMap<>(meta);
            updated.put("path", AttributeValue.fromS(OrgPaths.rebase(DynamoAttributes.string(meta, "path"), oldPrefix, newPrefix)));
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(updated).build());
        }
        for (UUID child : children(nodeId)) {
            rebaseSubtree(child, oldPrefix, newPrefix);
        }
    }

    public void archiveNode(UUID nodeId, String path) {
        Map<String, AttributeValue> meta = get(InsightKeys.nodeMeta(nodeId));
        if (!meta.isEmpty()) {
            Map<String, AttributeValue> updated = new HashMap<>(meta);
            updated.put("status", AttributeValue.fromS("ARCHIVED"));
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(updated).build());
        }
        List<UUID> ids = OrgPaths.nodeIds(path);
        if (ids.size() > 1) {
            dynamo.deleteItem(DeleteItemRequest.builder().tableName(table).key(InsightKeys.child(ids.get(ids.size() - 2), nodeId)).build());
        }
    }

    public void putGoal(TeamGoalSnapshot goal) {
        Map<String, AttributeValue> item = new HashMap<>(InsightKeys.goalMeta(goal.goalId()));
        item.put("nodePath", AttributeValue.fromS(goal.nodePath()));
        item.put("activityType", AttributeValue.fromS(goal.activityType()));
        item.put("status", AttributeValue.fromS(goal.status()));
        item.put("targetValue", DynamoAttributes.n(goal.targetValue()));
        item.put("startDate", AttributeValue.fromS(goal.startDate().toString()));
        if (goal.endDate() != null) {
            item.put("endDate", AttributeValue.fromS(goal.endDate().toString()));
        }
        dynamo.putItem(PutItemRequest.builder().tableName(table).item(item).build());
    }

    // ------------------------------------------------------------------ erasure

    /** Deletes every personal item of the employee; shared rollups contain no personal data and stay. */
    public int erase(UUID employeeId) {
        int[] deleted = {0};
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk")
                        .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS(InsightKeys.employeePk(employeeId))))
                        .projectionExpression("PK, SK")
                        .build())
                .items().forEach(item -> {
                    dynamo.deleteItem(DeleteItemRequest.builder().tableName(table).key(item).build());
                    deleted[0]++;
                });
        return deleted[0];
    }

    // ------------------------------------------------------------------ helpers

    private void countOnce(Map<String, AttributeValue> markerKey, Map<String, AttributeValue> rollupKey, Duration ttl) {
        Map<String, AttributeValue> marker = new HashMap<>(markerKey);
        marker.put("ttl", DynamoAttributes.n(clock.instant().plus(ttl).getEpochSecond()));
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(
                    TransactWriteItem.builder().put(Put.builder().tableName(table).item(marker)
                            .conditionExpression("attribute_not_exists(PK)").build()).build(),
                    TransactWriteItem.builder().update(Update.builder().tableName(table).key(rollupKey)
                            .updateExpression("ADD participants :one")
                            .expressionAttributeValues(Map.of(":one", DynamoAttributes.n(1))).build()).build()).build());
        } catch (TransactionCanceledException alreadyCounted) {
            if (!DynamoIdempotency.isDuplicate(alreadyCounted, 0)) {
                throw alreadyCounted;
            }
        }
    }

    /** Markers must outlive the latest event that can still land in their period (7-day backfill). */
    private static Duration markerTtl(Granularity g) {
        return switch (g) {
            case DAY -> Duration.ofDays(10);
            case WEEK -> Duration.ofDays(20);
            case MONTH -> Duration.ofDays(45);
        };
    }

    private TransactWriteItem add(Map<String, AttributeValue> key, BigDecimal quantity, int events, Duration ttl) {
        return TransactWriteItem.builder().update(Update.builder().tableName(table).key(key)
                        .updateExpression("ADD #sum :q, events :e SET #ttl = :ttl")
                        .expressionAttributeNames(Map.of("#sum", "sum", "#ttl", "ttl"))
                        .expressionAttributeValues(Map.of(":q", DynamoAttributes.n(quantity), ":e", DynamoAttributes.n(events),
                                ":ttl", DynamoAttributes.n(clock.instant().plus(ttl).getEpochSecond())))
                        .build())
                .build();
    }

    private List<UUID> children(UUID parentId) {
        List<UUID> ids = new ArrayList<>();
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk")
                        .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS(InsightKeys.childrenPk(parentId))))
                        .build())
                .items().forEach(item -> ids.add(UUID.fromString(DynamoAttributes.string(item, "SK").substring("NODE#".length()))));
        return ids;
    }

    private Map<String, AttributeValue> get(Map<String, AttributeValue> key) {
        Map<String, AttributeValue> item = dynamo.getItem(GetItemRequest.builder().tableName(table).key(key)
                .consistentRead(true).build()).item();
        return item == null ? Map.of() : item;
    }
}
