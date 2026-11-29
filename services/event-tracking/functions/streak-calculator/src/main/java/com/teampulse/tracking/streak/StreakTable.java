package com.teampulse.tracking.streak;

import com.teampulse.lambda.DynamoAttributes;
import com.teampulse.lambda.DynamoIdempotency;
import com.teampulse.tracking.streak.StreakCalculator.DayTotal;
import com.teampulse.tracking.streak.StreakCalculator.StreakState;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.Update;
import software.amazon.awssdk.services.dynamodb.model.BatchWriteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.WriteRequest;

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
 * DynamoDB adapter for {@code tp-streaks} (Backend.md §7.2):
 * <pre>
 *   EMP#&lt;emp&gt;   DAY#&lt;habit&gt;#&lt;yyyy-mm-dd&gt;   sum, target, ttl (400 d)
 *   EMP#&lt;emp&gt;   STREAK#&lt;habit&gt;            current, longest, lastMetPeriod, period, target, version
 *   EVT#&lt;id&gt;    STREAK                      idempotency marker, ttl (35 d)
 * </pre>
 */
public class StreakTable {

    static final Duration DAY_TTL = Duration.ofDays(400);
    private static final int MAX_STREAK_WRITE_ATTEMPTS = 3;

    private final DynamoDbClient dynamo;
    private final String table;
    private final Clock clock;

    public StreakTable(DynamoDbClient dynamo, String table, Clock clock) {
        this.dynamo = dynamo;
        this.table = table;
        this.clock = clock;
    }

    /**
     * Adds {@code delta} to the day total together with the idempotency marker, in one transaction.
     *
     * @return {@code false} if the event was already applied (duplicate delivery)
     */
    public boolean addToDay(UUID eventId, UUID employeeId, UUID habitId, LocalDate day, BigDecimal delta,
                            BigDecimal targetSnapshot) {
        long ttl = clock.instant().plus(DAY_TTL).getEpochSecond();
        TransactWriteItem marker = DynamoIdempotency.marker(table, eventId, "STREAK", clock);
        Map<String, AttributeValue> values = new HashMap<>();
        values.put(":delta", DynamoAttributes.n(delta));
        values.put(":ttl", DynamoAttributes.n(ttl));
        values.put(":target", targetSnapshot == null ? AttributeValue.fromNul(true) : DynamoAttributes.n(targetSnapshot));
        TransactWriteItem dayUpdate = TransactWriteItem.builder().update(Update.builder()
                        .tableName(table)
                        .key(key("EMP#" + employeeId, dayKey(habitId, day)))
                        .updateExpression("ADD #sum :delta SET #ttl = :ttl, #target = if_not_exists(#target, :target)")
                        .expressionAttributeNames(Map.of("#sum", "sum", "#ttl", "ttl", "#target", "target"))
                        .expressionAttributeValues(values)
                        .build())
                .build();
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(marker, dayUpdate).build());
            return true;
        } catch (TransactionCanceledException ex) {
            if (DynamoIdempotency.isDuplicate(ex, 0)) {
                return false;
            }
            throw ex;
        }
    }

    /** Day totals of one habit from {@code from} (inclusive) onwards. */
    public List<DayTotal> loadDays(UUID employeeId, UUID habitId, LocalDate from) {
        List<DayTotal> days = new ArrayList<>();
        Map<String, AttributeValue> startKey = null;
        do {
            QueryResponse page = dynamo.query(QueryRequest.builder()
                    .tableName(table)
                    .keyConditionExpression("PK = :pk AND SK BETWEEN :from AND :to")
                    .expressionAttributeValues(Map.of(
                            ":pk", AttributeValue.fromS("EMP#" + employeeId),
                            ":from", AttributeValue.fromS(dayKey(habitId, from)),
                            ":to", AttributeValue.fromS("DAY#" + habitId + "#9999")))
                    .exclusiveStartKey(startKey)
                    .build());
            for (Map<String, AttributeValue> item : page.items()) {
                String sk = DynamoAttributes.string(item, "SK");
                LocalDate date = LocalDate.parse(sk.substring(sk.lastIndexOf('#') + 1));
                BigDecimal target = item.containsKey("target") && item.get("target").n() != null
                        ? DynamoAttributes.decimal(item, "target") : null;
                days.add(new DayTotal(date, DynamoAttributes.decimal(item, "sum"), target));
            }
            startKey = page.hasLastEvaluatedKey() ? page.lastEvaluatedKey() : null;
        } while (startKey != null);
        return days;
    }

    /** The stored streak and its metadata, if any. */
    public Optional<StoredStreak> loadStreak(UUID employeeId, UUID habitId) {
        Map<String, AttributeValue> item = dynamo.getItem(GetItemRequest.builder()
                .tableName(table).key(key("EMP#" + employeeId, "STREAK#" + habitId)).consistentRead(true).build()).item();
        if (item == null || item.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new StoredStreak(
                new StreakState(DynamoAttributes.integer(item, "current"), DynamoAttributes.integer(item, "longest"),
                        DynamoAttributes.string(item, "lastMetPeriod")),
                StreakCalculator.Period.valueOf(Optional.ofNullable(DynamoAttributes.string(item, "period")).orElse("DAILY")),
                item.containsKey("target") ? DynamoAttributes.decimal(item, "target") : null,
                DynamoAttributes.integer(item, "version")));
    }

    /**
     * Writes the recomputed streak with optimistic locking on {@code version}; on a concurrent write the
     * caller's {@code recompute} runs again against fresh data.
     */
    public StreakState saveStreak(UUID employeeId, UUID habitId, StreakCalculator.Period period, BigDecimal target,
                                  java.util.function.Function<Optional<StoredStreak>, StreakState> recompute) {
        for (int attempt = 1; ; attempt++) {
            Optional<StoredStreak> stored = loadStreak(employeeId, habitId);
            StreakState state = recompute.apply(stored);
            int version = stored.map(StoredStreak::version).orElse(0);
            int longest = Math.max(state.longest(), stored.map(s -> s.state().longest()).orElse(0));
            StreakState toStore = new StreakState(state.current(), longest, state.lastMetPeriod());
            Map<String, AttributeValue> item = new HashMap<>(key("EMP#" + employeeId, "STREAK#" + habitId));
            item.put("current", DynamoAttributes.n(toStore.current()));
            item.put("longest", DynamoAttributes.n(toStore.longest()));
            item.put("period", AttributeValue.fromS(period.name()));
            item.put("version", DynamoAttributes.n(version + 1L));
            if (toStore.lastMetPeriod() != null) {
                item.put("lastMetPeriod", AttributeValue.fromS(toStore.lastMetPeriod()));
            }
            if (target != null) {
                item.put("target", DynamoAttributes.n(target));
            }
            try {
                dynamo.putItem(PutItemRequest.builder().tableName(table).item(item)
                        .conditionExpression("attribute_not_exists(PK) OR #v = :v")
                        .expressionAttributeNames(Map.of("#v", "version"))
                        .expressionAttributeValues(Map.of(":v", DynamoAttributes.n(version)))
                        .build());
                return toStore;
            } catch (ConditionalCheckFailedException ex) {
                if (attempt >= MAX_STREAK_WRITE_ATTEMPTS) {
                    throw ex; // message is retried by SQS
                }
            }
        }
    }

    /** Erasure: deletes every item of the employee (day totals and streaks). */
    public int deleteEmployee(UUID employeeId) {
        int deleted = 0;
        Map<String, AttributeValue> startKey = null;
        do {
            QueryResponse page = dynamo.query(QueryRequest.builder().tableName(table)
                    .keyConditionExpression("PK = :pk")
                    .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS("EMP#" + employeeId)))
                    .projectionExpression("PK, SK")
                    .exclusiveStartKey(startKey)
                    .build());
            List<WriteRequest> deletes = page.items().stream()
                    .map(i -> WriteRequest.builder().deleteRequest(DeleteRequest.builder().key(i).build()).build())
                    .toList();
            for (int from = 0; from < deletes.size(); from += 25) {
                List<WriteRequest> chunk = deletes.subList(from, Math.min(deletes.size(), from + 25));
                Map<String, List<WriteRequest>> unprocessed = Map.of(table, chunk);
                while (!unprocessed.isEmpty()) {
                    unprocessed = dynamo.batchWriteItem(BatchWriteItemRequest.builder().requestItems(unprocessed).build())
                            .unprocessedItems();
                }
                deleted += chunk.size();
            }
            startKey = page.hasLastEvaluatedKey() ? page.lastEvaluatedKey() : null;
        } while (startKey != null);
        return deleted;
    }

    static String dayKey(UUID habitId, LocalDate day) {
        return "DAY#" + habitId + "#" + day;
    }

    private static Map<String, AttributeValue> key(String pk, String sk) {
        return Map.of("PK", AttributeValue.fromS(pk), "SK", AttributeValue.fromS(sk));
    }

    /** A streak item as stored. */
    public record StoredStreak(StreakState state, StreakCalculator.Period period, BigDecimal target, int version) {
    }
}
