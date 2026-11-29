package com.teampulse.identity.infrastructure.auth;

import com.teampulse.identity.application.auth.EmployeeClaims;
import com.teampulse.identity.application.auth.TokenClaimsService;
import com.teampulse.security.TeamPulseJwtConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

/**
 * Adds the TeamPulse claims {@code org}, {@code home}, {@code grants} and {@code tz} to user access tokens
 * (Backend.md §4.4) and signs every token with the active key.
 *
 * <p>Claims are recomputed on every issuance <em>and refresh</em>, so a revoked grant disappears at the
 * next refresh (≤ 10 min) and a leaver can neither obtain nor refresh tokens (P1.4).
 */
public class TeamPulseTokenCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private static final Logger log = LoggerFactory.getLogger(TeamPulseTokenCustomizer.class);

    private final TokenClaimsService claimsService;
    private final String audience;
    private final String activeKeyId;

    public TeamPulseTokenCustomizer(TokenClaimsService claimsService, String audience, String activeKeyId) {
        this.claimsService = claimsService;
        this.audience = audience;
        this.activeKeyId = activeKeyId;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        context.getJwsHeader().keyId(activeKeyId);
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }
        // Claims end up in the authorization persisted by JdbcOAuth2AuthorizationService, whose Jackson
        // allow-list rejects JDK immutable collections (List.of, Stream.toList): use allow-listed types only,
        // otherwise /auth/userinfo and introspection fail to read the authorization back.
        context.getClaims().audience(Collections.singletonList(audience));
        if (AuthorizationGrantType.CLIENT_CREDENTIALS.equals(context.getAuthorizationGrantType())) {
            return; // service-to-service token: scopes only, no employee claims
        }

        UUID employeeId = parseEmployeeId(context.getPrincipal().getName());
        EmployeeClaims claims = claimsService.claimsForTokenIssuance(employeeId)
                .filter(EmployeeClaims::active)
                .orElseThrow(() -> {
                    log.info("Token issuance refused for an inactive or unknown employee");
                    return new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
                });

        context.getClaims()
                .subject(claims.employeeId().toString())
                .claim(TeamPulseJwtConverter.CLAIM_ORG, claims.orgId().toString())
                .claim(TeamPulseJwtConverter.CLAIM_GRANTS, new ArrayList<>(claims.grants()))
                .claim(TeamPulseJwtConverter.CLAIM_TIMEZONE, claims.timezone());
        Optional.ofNullable(claims.homePath())
                .ifPresent(home -> context.getClaims().claim(TeamPulseJwtConverter.CLAIM_HOME, home));
    }

    private static UUID parseEmployeeId(String principalName) {
        try {
            return UUID.fromString(principalName);
        } catch (IllegalArgumentException ex) {
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
        }
    }
}
