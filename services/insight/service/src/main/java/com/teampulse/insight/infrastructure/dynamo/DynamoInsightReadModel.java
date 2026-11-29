package com.teampulse.insight.infrastructure.dynamo;

import com.teampulse.insight.application.port.InsightReadModel;
import com.teampulse.insight.domain.KAnonymity.Cell;
import com.teampulse.insight.infrastructure.table.Granularity;
import com.teampulse.insight.infrastructure.table.InsightKeys;
import com.teampulse.security.NodeDirectory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BatchGetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.BatchGetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.KeysAndAttributes;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads {@code tp-insights}. Also serves as the service's {@link NodeDirectory}: the node directory items
 * are kept current by insight-aggregator from {@code OrgNode*} events.
 */
public class DynamoInsightReadModel implements InsightReadModel, NodeDirectory {

    private static final int BATCH_GET_LIMIT = 100;

    private final DynamoDbClient dynamo;
    private final String table;

    public DynamoInsightReadModel(DynamoDbClient dynamo, String table) {
        this.dynamo = dynamo;
        this.table = table;
    }

    @Override
    public Optional<String> currentPath(UUID nodeId) {
        Map<String, AttributeValue> item = get(InsightKeys.nodeMeta(nodeId));
        if (item.isEmpty() || !"ACTIVE".equals(s(item, "status"))) {
            return Optional.empty();
        }
        return Optional.ofNullable(s(item, "path"));
    }

    @Override
    public List<PersonalDay> personalDays(UUID employeeId, LocalDate from, LocalDate to) {
        List<PersonalDay> days = new ArrayList<>();
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk AND SK BETWEEN :from AND :to")
                        .expressionAttributeValues(Map.of(
                                ":pk", AttributeValue.fromS(InsightKeys.employeePk(employeeId)),
                                ":from", AttributeValue.fromS("D#" + from),
                                ":to", AttributeValue.fromS("D#" + to + "#~")))
                        .build())
                .items().forEach(item -> {
                    String[] sk = s(item, "SK").split("#"); // D, date, T, type
                    days.add(new PersonalDay(LocalDate.parse(sk[1]), sk[3], n(item, "sum"), n(item, "events").longValue()));
                });
        return days;
    }

    @Override
    public Map<String, Cell> nodeCells(UUID nodeId, Granularity granularity, List<String> periods, String type) {
        Map<String, Cell> cells = new HashMap<>();
        for (int from = 0; from < periods.size(); from += BATCH_GET_LIMIT) {
            List<Map<String, AttributeValue>> keys = new ArrayList<>();
            for (String period : periods.subList(from, Math.min(periods.size(), from + BATCH_GET_LIMIT))) {
                keys.add(InsightKeys.nodeRollup(nodeId, granularity, period, type));
            }
            Map<String, KeysAndAttributes> request = Map.of(table, KeysAndAttributes.builder().keys(keys).build());
            while (!request.isEmpty()) {
                BatchGetItemResponse response = dynamo.batchGetItem(BatchGetItemRequest.builder().requestItems(request).build());
                for (Map<String, AttributeValue> item : response.responses().getOrDefault(table, List.of())) {
                    String period = s(item, "SK").split("#")[1];
                    cells.put(period, new Cell(period, n(item, "sum"), n(item, "events").longValue(),
                            n(item, "participants").longValue()));
                }
                request = response.hasUnprocessedKeys() ? response.unprocessedKeys() : Map.of();
            }
        }
        return cells;
    }

    @Override
    public List<ChildNode> children(UUID nodeId) {
        List<ChildNode> children = new ArrayList<>();
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk")
                        .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS(InsightKeys.childrenPk(nodeId))))
                        .build())
                .items().forEach(item -> {
                    if (!"ARCHIVED".equals(s(item, "status"))) {
                        children.add(new ChildNode(UUID.fromString(s(item, "SK").substring("NODE#".length())), s(item, "name")));
                    }
                });
        return children;
    }

    @Override
    public Optional<TeamGoalMeta> teamGoal(UUID goalId) {
        Map<String, AttributeValue> item = get(InsightKeys.goalMeta(goalId));
        if (item.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new TeamGoalMeta(goalId, s(item, "nodePath"), s(item, "activityType"),
                item.containsKey("targetValue") ? n(item, "targetValue") : null));
    }

    @Override
    public Optional<Cell> teamGoalDay(UUID goalId, LocalDate day) {
        Map<String, AttributeValue> item = get(InsightKeys.goalRollup(goalId, day));
        if (item.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Cell(day.toString(), n(item, "sum"), n(item, "events").longValue(),
                n(item, "participants").longValue()));
    }

    @Override
    public List<UUID> organizations() {
        List<UUID> orgs = new ArrayList<>();
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk")
                        .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS("ORGS")))
                        .build())
                .items().forEach(item -> orgs.add(UUID.fromString(s(item, "SK").substring("ORG#".length()))));
        return orgs;
    }

    private Map<String, AttributeValue> get(Map<String, AttributeValue> key) {
        Map<String, AttributeValue> item = dynamo.getItem(GetItemRequest.builder().tableName(table).key(key).build()).item();
        return item == null ? Map.of() : item;
    }

    private static String s(Map<String, AttributeValue> item, String name) {
        AttributeValue v = item.get(name);
        return v == null ? null : v.s();
    }

    private static BigDecimal n(Map<String, AttributeValue> item, String name) {
        AttributeValue v = item.get(name);
        return v == null || v.n() == null ? BigDecimal.ZERO : new BigDecimal(v.n());
    }
}
