package com.teampulse.tracking.infrastructure.dynamo;

import com.teampulse.tracking.application.port.StreakReader;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BatchGetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.BatchGetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.KeysAndAttributes;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads {@code tp-streaks} (Backend.md §7.2 access patterns): streak list = Query {@code begins_with
 * STREAK#}; progress rings = BatchGetItem of day items (≤ 100 keys per call, unprocessed keys retried).
 */
public class DynamoStreakReader implements StreakReader {

    private static final int BATCH_GET_LIMIT = 100;

    private final DynamoDbClient dynamo;
    private final String table;

    public DynamoStreakReader(DynamoDbClient dynamo, String table) {
        this.dynamo = dynamo;
        this.table = table;
    }

    @Override
    public List<StreakView> streaks(UUID employeeId) {
        return dynamo.queryPaginator(QueryRequest.builder()
                        .tableName(table)
                        .keyConditionExpression("PK = :pk AND begins_with(SK, :prefix)")
                        .expressionAttributeValues(Map.of(
                                ":pk", AttributeValue.fromS("EMP#" + employeeId),
                                ":prefix", AttributeValue.fromS("STREAK#")))
                        .build())
                .items().stream()
                .map(item -> new StreakView(
                        UUID.fromString(item.get("SK").s().substring("STREAK#".length())),
                        intOf(item, "current"), intOf(item, "longest"),
                        item.containsKey("period") ? item.get("period").s() : "DAILY",
                        item.containsKey("lastMetPeriod") ? item.get("lastMetPeriod").s() : null))
                .toList();
    }

    @Override
    public Map<HabitDay, BigDecimal> dayTotals(UUID employeeId, List<HabitDay> keys) {
        Map<HabitDay, BigDecimal> totals = new HashMap<>();
        for (int from = 0; from < keys.size(); from += BATCH_GET_LIMIT) {
            List<Map<String, AttributeValue>> batch = new ArrayList<>();
            for (HabitDay key : keys.subList(from, Math.min(keys.size(), from + BATCH_GET_LIMIT))) {
                batch.add(Map.of("PK", AttributeValue.fromS("EMP#" + employeeId),
                        "SK", AttributeValue.fromS(dayKey(key.habitId(), key.day()))));
            }
            Map<String, KeysAndAttributes> request = Map.of(table, KeysAndAttributes.builder().keys(batch).build());
            while (!request.isEmpty()) {
                BatchGetItemResponse response = dynamo.batchGetItem(BatchGetItemRequest.builder().requestItems(request).build());
                response.responses().getOrDefault(table, List.of()).forEach(item -> {
                    String sk = item.get("SK").s();
                    String[] parts = sk.split("#");
                    totals.put(new HabitDay(UUID.fromString(parts[1]), LocalDate.parse(parts[2])),
                            item.containsKey("sum") ? new BigDecimal(item.get("sum").n()) : BigDecimal.ZERO);
                });
                request = response.hasUnprocessedKeys() ? response.unprocessedKeys() : Map.of();
            }
        }
        return totals;
    }

    private static String dayKey(UUID habitId, LocalDate day) {
        return "DAY#" + habitId + "#" + day;
    }

    private static int intOf(Map<String, AttributeValue> item, String name) {
        AttributeValue v = item.get(name);
        return v == null || v.n() == null ? 0 : Integer.parseInt(v.n());
    }
}
