package com.teampulse.persistence.idempotency;

import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.IdempotencyKeyReusedException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.PreconditionRequiredException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * {@code Idempotency-Key} handling for creating POSTs (Backend.md §8.1, ADR-029):
 * same key + same body within 24 h → the original response; same key + different body → 422.
 *
 * <p>The key row is inserted in the <em>caller's</em> transaction before the action runs, so a failed
 * action rolls the key back too and the client may retry. Concurrent duplicates block on the unique
 * key until the first transaction finishes, then replay its stored response.
 */
public class IdempotencyStore {

    public static final String HEADER = "Idempotency-Key";

    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_-]{8,100}");

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;

    public IdempotencyStore(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Executes {@code action} at most once per (scope, principal, key).
     *
     * @param scope        operation name, e.g. {@code activities.create}
     * @param principalId  the caller; keys are private to each caller
     * @param key          raw header value
     * @param request      request body, hashed to detect key reuse with a different body
     * @param responseType type used to deserialize a replayed response
     * @param status       HTTP status the action's response is returned with (e.g. 201)
     * @param action       the business operation; runs inside the caller's transaction
     */
    public <T> IdempotentResult<T> execute(String scope, UUID principalId, String key, Object request,
                                           Class<T> responseType, int status, Supplier<T> action) {
        requireTransaction();
        validateKey(key);
        String requestHash = sha256(jsonMapper.writeValueAsBytes(request));

        int inserted = jdbc.sql("""
                        INSERT INTO idempotency_key (scope, principal_id, idem_key, request_hash, created_at)
                        VALUES (:scope, :principal, :key, :hash, now())
                        ON CONFLICT (scope, principal_id, idem_key) DO NOTHING""")
                .param("scope", scope).param("principal", principalId).param("key", key).param("hash", requestHash)
                .update();

        if (inserted == 1) {
            T response = action.get();
            jdbc.sql("""
                            UPDATE idempotency_key SET response_status = :status, response_body = :body
                            WHERE scope = :scope AND principal_id = :principal AND idem_key = :key""")
                    .param("status", status).param("body", jsonMapper.writeValueAsString(response))
                    .param("scope", scope).param("principal", principalId).param("key", key)
                    .update();
            return new IdempotentResult<>(response, status, false);
        }
        return replay(scope, principalId, key, requestHash, responseType);
    }

    private <T> IdempotentResult<T> replay(String scope, UUID principalId, String key, String requestHash,
                                           Class<T> responseType) {
        StoredKey stored = find(scope, principalId, key)
                .orElseThrow(() -> new ConflictException("Idempotency key state changed concurrently; retry"));
        if (!stored.requestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException();
        }
        if (stored.responseBody() == null) {
            throw new ConflictException("A request with this Idempotency-Key is still in progress");
        }
        T body = jsonMapper.readValue(stored.responseBody(), responseType);
        return new IdempotentResult<>(body, stored.responseStatus(), true);
    }

    private Optional<StoredKey> find(String scope, UUID principalId, String key) {
        return jdbc.sql("""
                        SELECT request_hash, response_status, response_body FROM idempotency_key
                        WHERE scope = :scope AND principal_id = :principal AND idem_key = :key""")
                .param("scope", scope).param("principal", principalId).param("key", key)
                .query((rs, n) -> new StoredKey(rs.getString(1), rs.getInt(2), rs.getString(3)))
                .optional();
    }

    /** Keys are only honoured for 24 h; older rows are removed hourly. */
    @Scheduled(cron = "${teampulse.idempotency.cleanup-cron:0 7 * * * *}")
    public void purgeExpired() {
        jdbc.sql("DELETE FROM idempotency_key WHERE created_at < now() - interval '24 hours'").update();
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw new PreconditionRequiredException(HEADER);
        }
        if (!VALID_KEY.matcher(key).matches()) {
            throw new InvalidRequestException(HEADER, "Idempotency-Key must be 8-100 characters of [A-Za-z0-9_-]");
        }
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("IdempotencyStore must run inside the business transaction");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    private record StoredKey(String requestHash, int responseStatus, String responseBody) {
    }
}
