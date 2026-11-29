package com.teampulse.identity.infrastructure.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * {@code teampulse.auth.*}: token service settings (ADR-005, Backend.md §9.1). Secrets (client secrets,
 * the JWK set) are injected from Secrets Manager as environment variables, never stored in the image.
 *
 * @param issuer             token issuer — the public origin; all endpoints live under {@code /auth}
 * @param audience           audience of access tokens
 * @param accessTokenTtl     10 minutes: grant changes reach every service within this window
 * @param refreshTokenTtl    absolute BFF session lifetime (8 h)
 * @param signingKeys        JWK set JSON with private keys; the newest key is published ≥ 24 h before use
 * @param activeKeyId        {@code kid} used to sign new tokens
 * @param allowEphemeralKeys local/test only: generate a throw-away key when no JWK set is configured
 * @param bffClient          the browser-facing confidential client
 * @param serviceClients     client-credentials clients of internal services
 */
@ConfigurationProperties("teampulse.auth")
public record AuthProperties(
        String issuer,
        String audience,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        String signingKeys,
        String activeKeyId,
        boolean allowEphemeralKeys,
        BffClient bffClient,
        List<ServiceClient> serviceClients) {

    public AuthProperties {
        audience = audience == null ? "teampulse-api" : audience;
        accessTokenTtl = accessTokenTtl == null ? Duration.ofMinutes(10) : accessTokenTtl;
        refreshTokenTtl = refreshTokenTtl == null ? Duration.ofHours(8) : refreshTokenTtl;
        serviceClients = serviceClients == null ? List.of() : List.copyOf(serviceClients);
    }

    /** The web-bff OAuth client: authorization code + PKCE + refresh-token rotation. */
    public record BffClient(String clientId, String clientSecret, List<String> redirectUris,
                            List<String> postLogoutRedirectUris) {
    }

    /** An internal service using client credentials with {@code internal:*} scopes. */
    public record ServiceClient(String clientId, String clientSecret, List<String> scopes) {
    }
}
