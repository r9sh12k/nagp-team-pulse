package com.teampulse.test;

import com.teampulse.security.Grant;
import com.teampulse.security.TeamPulseJwtConverter;
import com.teampulse.security.TeamPulsePrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Builds access tokens shaped exactly like identity-service's (Backend.md §4.4) for MockMvc tests,
 * including the authorization-matrix suites:
 *
 * <pre>{@code
 * mvc.perform(get("/api/v1/habits").with(TestJwts.employee(orgId, homePath).grant("MANAGER:/o/b").build()))
 * }</pre>
 */
public final class TestJwts {

    private final UUID employeeId;
    private final UUID orgId;
    private final String homePath;
    private final List<String> grants = new ArrayList<>();
    private ZoneId timezone = ZoneId.of("Asia/Kolkata");

    private TestJwts(UUID employeeId, UUID orgId, String homePath) {
        this.employeeId = employeeId;
        this.orgId = orgId;
        this.homePath = homePath;
    }

    public static TestJwts employee(UUID orgId, String homePath) {
        return new TestJwts(UUID.randomUUID(), orgId, homePath);
    }

    public static TestJwts employee(UUID employeeId, UUID orgId, String homePath) {
        return new TestJwts(employeeId, orgId, homePath);
    }

    /** Adds a grant in token form, e.g. {@code MANAGER:/o/b}. */
    public TestJwts grant(String grantClaim) {
        Grant.parse(grantClaim); // fail fast on typos in tests
        grants.add(grantClaim);
        return this;
    }

    public TestJwts timezone(String zone) {
        this.timezone = ZoneId.of(zone);
        return this;
    }

    public UUID employeeId() {
        return employeeId;
    }

    /** The principal the converter will produce for this token. */
    public TeamPulsePrincipal principal() {
        return new TeamPulsePrincipal(employeeId, orgId, homePath, grants.stream().map(Grant::parse).toList(), timezone);
    }

    /**
     * A MockMvc post-processor authenticating the request with this token, converted by the production
     * {@link TeamPulseJwtConverter} so tests exercise the same principal mapping as real requests.
     */
    public RequestPostProcessor build() {
        return SecurityMockMvcRequestPostProcessors.authentication(new TeamPulseJwtConverter().convert(jwt()));
    }

    /** The raw token. */
    public Jwt jwt() {
        Jwt.Builder builder = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(employeeId.toString())
                .audience(List.of("teampulse-api"))
                .issuer("https://teampulse.example.com/auth")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600))
                .claim(TeamPulseJwtConverter.CLAIM_ORG, orgId.toString())
                .claim(TeamPulseJwtConverter.CLAIM_GRANTS, List.copyOf(grants))
                .claim(TeamPulseJwtConverter.CLAIM_TIMEZONE, timezone.getId());
        if (homePath != null) {
            builder.claim(TeamPulseJwtConverter.CLAIM_HOME, homePath);
        }
        return builder.build();
    }

    /** A client-credentials token of another service with the given scope, e.g. {@code internal:habit.read}. */
    public static JwtRequestPostProcessor serviceClient(String clientId, String scope) {
        return SecurityMockMvcRequestPostProcessors.jwt()
                .jwt(j -> j.subject(clientId).claim("scope", scope))
                .authorities(new org.springframework.security.core.authority.SimpleGrantedAuthority("SCOPE_" + scope));
    }
}
