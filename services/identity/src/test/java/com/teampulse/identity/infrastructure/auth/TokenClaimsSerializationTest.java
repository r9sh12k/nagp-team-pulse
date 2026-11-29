package com.teampulse.identity.infrastructure.auth;

import com.teampulse.identity.application.auth.EmployeeClaims;
import com.teampulse.identity.application.auth.TokenClaimsService;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.jackson.SecurityJacksonModules;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Claims stored in the persisted authorization must survive Spring Security's allow-listed Jackson mapper,
 * otherwise {@code /auth/userinfo} fails ("Could not resolve type id ImmutableCollections$ListN").
 */
class TokenClaimsSerializationTest {

    /** The mapper JdbcOAuth2AuthorizationService builds for its JSON columns. */
    private static final JsonMapper AUTHORIZATION_MAPPER = JsonMapper.builder()
            .addModules(SecurityJacksonModules.getModules(TokenClaimsSerializationTest.class.getClassLoader()))
            .build();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    @Test
    void accessTokenClaimsSurviveTheAuthorizationServiceSerialization() {
        UUID employeeId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        // Stream.toList(), like TokenClaimsService.effectiveGrants(): an ImmutableCollections$ListN
        List<String> grants = Stream.of("ORG_ADMIN:/" + orgId, "MANAGER:/" + orgId + "/bu").toList();
        EmployeeClaims employee = new EmployeeClaims(employeeId, orgId, "Admin", "admin@example.com", "/" + orgId,
                grants, "UTC", true);
        // Plain stub (no Mockito: its inline mock maker cannot always self-attach, e.g. in containers)
        TokenClaimsService claimsService = new TokenClaimsService(null, null, null, null, null, null) {
            @Override
            public Optional<EmployeeClaims> claimsForTokenIssuance(UUID id) {
                return Optional.of(employee).filter(e -> e.employeeId().equals(id));
            }
        };
        JwtEncodingContext context = JwtEncodingContext
                .with(JwsHeader.with(SignatureAlgorithm.RS256), JwtClaimsSet.builder())
                .principal(new TestingAuthenticationToken(employeeId.toString(), null))
                .tokenType(OAuth2TokenType.ACCESS_TOKEN)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .build();

        new TeamPulseTokenCustomizer(claimsService, "teampulse-api", "kid-1").customize(context);
        Map<String, Object> claims = context.getClaims().build().getClaims();

        Map<String, Object> restored = AUTHORIZATION_MAPPER.readValue(AUTHORIZATION_MAPPER.writeValueAsString(claims), MAP);
        assertThat(restored.get("aud")).isEqualTo(List.of("teampulse-api"));
        assertThat(restored.get("grants")).isEqualTo(grants);
    }

    @Test
    void jdkImmutableListsAreRejectedByThatMapper() {
        // Guards the test above: if this starts passing, the allow-list changed and the workaround can go.
        String json = AUTHORIZATION_MAPPER.writeValueAsString(new HashMap<>(Map.of("grants", List.of("a", "b", "c"))));

        assertThatThrownBy(() -> AUTHORIZATION_MAPPER.readValue(json, MAP)).hasMessageContaining("ImmutableCollections");
    }
}
