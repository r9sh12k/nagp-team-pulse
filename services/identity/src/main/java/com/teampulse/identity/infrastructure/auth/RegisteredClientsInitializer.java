package com.teampulse.identity.infrastructure.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

import java.util.UUID;

/**
 * Registers (or updates) the OAuth clients from configuration at start-up: {@code web-bff} as a
 * confidential client with authorization code + PKCE + refresh-token rotation, and one
 * client-credentials client per internal service (P1.4). Idempotent across tasks and restarts.
 */
public class RegisteredClientsInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RegisteredClientsInitializer.class);

    private final RegisteredClientRepository clients;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties properties;

    public RegisteredClientsInitializer(RegisteredClientRepository clients, PasswordEncoder passwordEncoder,
                                        AuthProperties properties) {
        this.clients = clients;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        AuthProperties.BffClient bff = properties.bffClient();
        if (bff == null || bff.clientId() == null) {
            throw new IllegalStateException("teampulse.auth.bff-client is required");
        }
        upsert(bffClient(bff));
        properties.serviceClients().forEach(sc -> upsert(serviceClient(sc)));
        log.info("Registered OAuth clients: {} + {} service clients", bff.clientId(), properties.serviceClients().size());
    }

    private RegisteredClient bffClient(AuthProperties.BffClient bff) {
        RegisteredClient.Builder builder = builderFor(bff.clientId())
                .clientName("TeamPulse web BFF")
                .clientSecret(passwordEncoder.encode(requireSecret(bff.clientId(), bff.clientSecret())))
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .scope(OidcScopes.OPENID)
                .scope(OidcScopes.PROFILE)
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(false).build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(properties.accessTokenTtl())
                        .refreshTokenTimeToLive(properties.refreshTokenTtl())
                        .reuseRefreshTokens(false) // rotation: every refresh issues a new refresh token
                        .build());
        bff.redirectUris().forEach(builder::redirectUri);
        if (bff.postLogoutRedirectUris() != null) {
            bff.postLogoutRedirectUris().forEach(builder::postLogoutRedirectUri);
        }
        return builder.build();
    }

    private RegisteredClient serviceClient(AuthProperties.ServiceClient sc) {
        if (sc.clientId() == null || sc.clientId().isBlank() || sc.scopes() == null || sc.scopes().isEmpty()) {
            throw new IllegalStateException("Every teampulse.auth.service-clients entry needs a client-id and scopes");
        }
        RegisteredClient.Builder builder = builderFor(sc.clientId())
                .clientName("TeamPulse service " + sc.clientId())
                .clientSecret(passwordEncoder.encode(requireSecret(sc.clientId(), sc.clientSecret())))
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(properties.accessTokenTtl()).build());
        sc.scopes().forEach(scope -> {
            if (!scope.startsWith("internal:")) {
                throw new IllegalStateException("Service client scopes must start with internal: (" + scope + ")");
            }
            builder.scope(scope);
        });
        return builder.build();
    }

    /** Keeps the existing registration id so updates do not orphan stored authorizations. */
    private RegisteredClient.Builder builderFor(String clientId) {
        RegisteredClient existing = clients.findByClientId(clientId);
        String id = existing != null ? existing.getId() : UUID.randomUUID().toString();
        return RegisteredClient.withId(id).clientId(clientId);
    }

    private void upsert(RegisteredClient client) {
        clients.save(client);
    }

    private static String requireSecret(String clientId, String secret) {
        if (secret == null || secret.length() < 24) {
            throw new IllegalStateException("Client " + clientId + " needs a secret of at least 24 characters");
        }
        return secret;
    }
}
