package com.teampulse.insight.aggregator;

import com.teampulse.lambda.LambdaEnvironment;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Pseudonymous participant markers for distinct counting (ADR-006): HMAC-SHA256 of the employee id with
 * a secret key from Secrets Manager. Shared rollups never contain an employee id, and without the key a
 * marker cannot be linked back to a person.
 *
 * <p>Thread-safe: a fresh {@link Mac} is created per call (cheap compared to the DynamoDB round trip).
 */
public final class ParticipantHasher {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public ParticipantHasher(String secret) {
        if (secret == null || secret.length() < 32) {
            throw new IllegalStateException("The participant HMAC key must be at least 32 characters");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    /**
     * Resolves the key on first use rather than at init: under SnapStart nothing secret may be captured in
     * the snapshot. {@code TP_PARTICIPANT_HMAC_KEY} (local/tests) wins over
     * {@code TP_PARTICIPANT_HMAC_KEY_SECRET} (the Secrets Manager ARN used in AWS).
     */
    public static Supplier<ParticipantHasher> lazilyFrom(LambdaEnvironment env) {
        return new Supplier<>() {
            private volatile ParticipantHasher instance;

            @Override
            public ParticipantHasher get() {
                ParticipantHasher local = instance;
                if (local == null) {
                    local = new ParticipantHasher(resolveKey(env));
                    instance = local;
                }
                return local;
            }
        };
    }

    private static String resolveKey(LambdaEnvironment env) {
        String direct = env.getOrDefault("TP_PARTICIPANT_HMAC_KEY", null);
        if (direct != null) {
            return direct;
        }
        try (SecretsManagerClient secrets = SecretsManagerClient.builder()
                .httpClientBuilder(UrlConnectionHttpClient.builder()).build()) {
            return secrets.getSecretValue(r -> r.secretId(env.require("TP_PARTICIPANT_HMAC_KEY_SECRET"))).secretString();
        }
    }

    public String hash(UUID employeeId) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal(employeeId.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC computation failed", ex);
        }
    }
}
