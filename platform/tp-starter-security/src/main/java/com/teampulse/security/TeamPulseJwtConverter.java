package com.teampulse.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Converts a validated JWT into an authentication object.
 *
 * <ul>
 *   <li>User tokens (they carry an {@code org} claim) become {@link TeamPulseAuthentication}.</li>
 *   <li>Client-credentials tokens of other services become a plain {@link JwtAuthenticationToken} whose
 *       authorities are its scopes ({@code SCOPE_internal:*}), ADR-010.</li>
 * </ul>
 * A user token with malformed TeamPulse claims is rejected (401) instead of being half-trusted.
 */
public class TeamPulseJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    public static final String CLAIM_ORG = "org";
    public static final String CLAIM_HOME = "home";
    public static final String CLAIM_GRANTS = "grants";
    public static final String CLAIM_TIMEZONE = "tz";

    private static final Logger log = LoggerFactory.getLogger(TeamPulseJwtConverter.class);

    private final JwtGrantedAuthoritiesConverter scopeConverter = new JwtGrantedAuthoritiesConverter();

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Collection<GrantedAuthority> authorities = scopeConverter.convert(jwt);
        if (!jwt.hasClaim(CLAIM_ORG)) {
            return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
        }
        return new TeamPulseAuthentication(jwt, toPrincipal(jwt), authorities);
    }

    private static TeamPulsePrincipal toPrincipal(Jwt jwt) {
        try {
            List<String> rawGrants = jwt.hasClaim(CLAIM_GRANTS) ? jwt.getClaimAsStringList(CLAIM_GRANTS) : List.of();
            List<Grant> grants = rawGrants.stream().map(Grant::parse).toList();
            String tz = jwt.getClaimAsString(CLAIM_TIMEZONE);
            return new TeamPulsePrincipal(
                    UUID.fromString(jwt.getSubject()),
                    UUID.fromString(jwt.getClaimAsString(CLAIM_ORG)),
                    jwt.getClaimAsString(CLAIM_HOME),
                    grants,
                    tz == null ? null : ZoneId.of(tz));
        } catch (IllegalArgumentException | DateTimeException ex) {
            // Never log the token itself; the jti is enough to correlate with the issuer's audit log.
            log.warn("Rejecting token with malformed TeamPulse claims (jti={}): {}", jwt.getId(), ex.getMessage());
            throw new BadCredentialsException("Malformed TeamPulse token claims", ex);
        }
    }
}
