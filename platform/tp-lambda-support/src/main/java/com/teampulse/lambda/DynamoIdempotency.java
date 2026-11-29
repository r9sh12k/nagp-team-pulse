package com.teampulse.lambda;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional idempotency markers for DynamoDB (ADR-018): the marker {@code PK=EVT#<eventId>} is
 * written with {@code attribute_not_exists} <em>inside the same</em> {@code TransactWriteItems} as the
 * business update. A redelivered event cancels the whole transaction on the marker's condition, so a
 * counter can never be incremented twice.
 */
public final class DynamoIdempotency {

    /** Markers live as long as the EventBridge archive replay window. */
    public static final Duration MARKER_TTL = Duration.ofDays(35);

    private DynamoIdempotency() {
    }

    /**
     * The marker put to include as the <em>first</em> item of a transaction.
     *
     * @param consumer distinguishes consumers sharing a table (e.g. {@code progress#<challengeId>})
     */
    public static TransactWriteItem marker(String table, UUID eventId, String consumer, Clock clock) {
        long ttl = clock.instant().plus(MARKER_TTL).getEpochSecond();
        return TransactWriteItem.builder().put(Put.builder()
                        .tableName(table)
                        .item(Map.of(
                                "PK", AttributeValue.fromS("EVT#" + eventId),
                                "SK", AttributeValue.fromS(consumer),
                                "ttl", AttributeValue.fromN(Long.toString(ttl))))
                        .conditionExpression("attribute_not_exists(PK)")
                        .build())
                .build();
    }

    /**
     * {@code true} if the transaction was cancelled because the marker at {@code markerIndex} already
     * existed, i.e. the event was already applied. Other items may have failed their conditions too
     * (counters moved on since the first delivery); that is irrelevant once the marker proves the event
     * was applied, and treating it as a failure would retry the message until it is dead-lettered.
     */
    public static boolean isDuplicate(TransactionCanceledException ex, int markerIndex) {
        List<CancellationReason> reasons = ex.cancellationReasons();
        return reasons != null && reasons.size() > markerIndex
                && "ConditionalCheckFailed".equals(reasons.get(markerIndex).code());
    }
}
