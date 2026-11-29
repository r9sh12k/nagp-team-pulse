package com.teampulse.persistence.idempotency;

/**
 * Outcome of an idempotent operation.
 *
 * @param body     response body (original or replayed)
 * @param status   HTTP status of the original response
 * @param replayed {@code true} if this is a replay of an earlier request with the same key and body
 */
public record IdempotentResult<T>(T body, int status, boolean replayed) {
}
