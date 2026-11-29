package com.teampulse.challenge.badges;

import com.teampulse.challenge.infrastructure.table.ChallengeKeys;
import com.teampulse.events.ChallengeEvents.BadgeRule;
import com.teampulse.events.ChallengeEvents.BadgeRulesPublished;
import com.teampulse.lambda.DynamoAttributes;
import com.teampulse.lambda.DynamoIdempotency;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.Update;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DynamoDB adapter of badge-evaluator: rule snapshots, running totals and awarded badges in
 * {@code tp-challenge}.
 *
 * <p><b>Exactly-once awards:</b> the badge item is created with {@code attribute_not_exists}; only the
 * creator emits {@code BadgeAwarded}. An {@code emitted} flag is set after emission, so if the function
 * died in between, the retry sees {@code emitted = false} and emits (with the same deterministic event id).
 */
public class BadgeTable {

    private static final TypeReference<List<BadgeRule>> RULE_LIST = new TypeReference<>() {
    };

    private final DynamoDbClient dynamo;
    private final String table;
    private final JsonMapper json;
    private final Clock clock;

    public BadgeTable(DynamoDbClient dynamo, String table, JsonMapper json, Clock clock) {
        this.dynamo = dynamo;
        this.table = table;
        this.json = json;
        this.clock = clock;
    }

    /** Stores a rule snapshot unless a newer version is already stored. */
    public void putRules(BadgeRulesPublished published) {
        Map<String, AttributeValue> item = new HashMap<>(ChallengeKeys.ruleSnapshot(published.orgId()));
        item.put("ruleVersion", DynamoAttributes.n(published.ruleVersion()));
        item.put("rules", AttributeValue.fromS(json.writeValueAsString(published.rules())));
        try {
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(item)
                    .conditionExpression("attribute_not_exists(PK) OR ruleVersion < :v")
                    .expressionAttributeValues(Map.of(":v", DynamoAttributes.n(published.ruleVersion())))
                    .build());
        } catch (ConditionalCheckFailedException stale) {
            // older or same snapshot: nothing to do
        }
    }

    /** The organization's current rule snapshot (empty if none was published yet). */
    public RuleSnapshot rules(UUID orgId) {
        Map<String, AttributeValue> item = get(ChallengeKeys.ruleSnapshot(orgId));
        if (item.isEmpty()) {
            return new RuleSnapshot(0, List.of());
        }
        return new RuleSnapshot(DynamoAttributes.integer(item, "ruleVersion"),
                json.readValue(DynamoAttributes.string(item, "rules"), RULE_LIST));
    }

    /**
     * Adds {@code quantity} to the employee's running total of a type, idempotently.
     *
     * @return the new running total
     */
    public BigDecimal addToTotal(UUID eventId, UUID employeeId, String activityType, BigDecimal quantity) {
        Update update = Update.builder().tableName(table).key(ChallengeKeys.runningTotal(employeeId, activityType))
                .updateExpression("ADD #total :q")
                .expressionAttributeNames(Map.of("#total", "total"))
                .expressionAttributeValues(Map.of(":q", DynamoAttributes.n(quantity)))
                .build();
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(
                    DynamoIdempotency.marker(table, eventId, "badge-total", clock),
                    TransactWriteItem.builder().update(update).build()).build());
        } catch (TransactionCanceledException ex) {
            if (!DynamoIdempotency.isDuplicate(ex, 0)) {
                throw ex;
            }
        }
        return DynamoAttributes.decimal(get(ChallengeKeys.runningTotal(employeeId, activityType)), "total");
    }

    /** Outcome of an award attempt. */
    public enum AwardOutcome {
        /** Newly awarded or awarded earlier but never announced: the caller must emit {@code BadgeAwarded}. */
        EMIT,
        /** Awarded and announced before: nothing to do. */
        ALREADY_AWARDED
    }

    public AwardOutcome award(UUID employeeId, BadgeRule rule, int ruleVersion) {
        Map<String, AttributeValue> item = new HashMap<>(ChallengeKeys.badge(employeeId, rule.badgeCode()));
        item.put("name", AttributeValue.fromS(rule.name()));
        item.put("awardedAt", AttributeValue.fromS(clock.instant().toString()));
        item.put("ruleVersion", DynamoAttributes.n(ruleVersion));
        item.put("emitted", AttributeValue.fromBool(false));
        try {
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(item)
                    .conditionExpression("attribute_not_exists(PK)").build());
            return AwardOutcome.EMIT;
        } catch (ConditionalCheckFailedException exists) {
            boolean emitted = DynamoAttributes.bool(get(ChallengeKeys.badge(employeeId, rule.badgeCode())), "emitted");
            return emitted ? AwardOutcome.ALREADY_AWARDED : AwardOutcome.EMIT;
        }
    }

    public void markEmitted(UUID employeeId, String badgeCode) {
        dynamo.updateItem(UpdateItemRequest.builder().tableName(table).key(ChallengeKeys.badge(employeeId, badgeCode))
                .updateExpression("SET emitted = :t")
                .expressionAttributeValues(Map.of(":t", AttributeValue.fromBool(true)))
                .build());
    }

    /** Erasure: deletes the employee's badges and running totals. */
    public int erase(UUID employeeId) {
        int[] deleted = {0};
        dynamo.queryPaginator(QueryRequest.builder().tableName(table)
                        .keyConditionExpression("PK = :pk")
                        .expressionAttributeValues(Map.of(":pk", AttributeValue.fromS(ChallengeKeys.employeePk(employeeId))))
                        .build())
                .items().forEach(item -> {
                    String sk = DynamoAttributes.string(item, "SK");
                    if (sk.startsWith(ChallengeKeys.BADGE_PREFIX) || sk.startsWith("TOT#")) {
                        dynamo.deleteItem(DeleteItemRequest.builder().tableName(table)
                                .key(Map.of("PK", item.get("PK"), "SK", item.get("SK"))).build());
                        deleted[0]++;
                    }
                });
        return deleted[0];
    }

    private Map<String, AttributeValue> get(Map<String, AttributeValue> key) {
        Map<String, AttributeValue> item = dynamo.getItem(GetItemRequest.builder().tableName(table).key(key)
                .consistentRead(true).build()).item();
        return item == null ? Map.of() : item;
    }

    /** A published rule snapshot. */
    public record RuleSnapshot(int version, List<BadgeRule> rules) {
    }
}
