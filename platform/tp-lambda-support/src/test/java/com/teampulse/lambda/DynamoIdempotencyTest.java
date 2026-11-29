package com.teampulse.lambda;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import static org.assertj.core.api.Assertions.assertThat;

class DynamoIdempotencyTest {

    @Test
    void aFailedMarkerConditionMeansDuplicateEvenIfCountersFailedToo() {
        // Redelivery: the marker exists AND the optimistic counter condition no longer matches.
        assertThat(DynamoIdempotency.isDuplicate(cancelled("ConditionalCheckFailed", "ConditionalCheckFailed"), 0)).isTrue();
        assertThat(DynamoIdempotency.isDuplicate(cancelled("ConditionalCheckFailed", "None"), 0)).isTrue();
    }

    @Test
    void aConflictOnAnotherItemIsARealFailureToRetry() {
        assertThat(DynamoIdempotency.isDuplicate(cancelled("None", "ConditionalCheckFailed"), 0)).isFalse();
        assertThat(DynamoIdempotency.isDuplicate(cancelled("TransactionConflict", "None"), 0)).isFalse();
    }

    private static TransactionCanceledException cancelled(String... codes) {
        CancellationReason[] reasons = new CancellationReason[codes.length];
        for (int i = 0; i < codes.length; i++) {
            reasons[i] = CancellationReason.builder().code(codes[i]).build();
        }
        return TransactionCanceledException.builder().cancellationReasons(reasons).message("cancelled").build();
    }
}
