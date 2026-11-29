package com.teampulse.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Makes every servlet service an OAuth2 resource server with TeamPulse defaults (Backend.md §9.1,
 * P1.5): issuer/audience/expiry validation (via {@code spring.security.oauth2.resourceserver.jwt.*}),
 * stateless sessions, Problem Details for 401/403, method security with the {@code @authz} evaluator,
 * and {@code /internal/**} restricted to service clients holding an {@code internal:*} scope.
 *
 * <p>Services with special needs (identity's authorization server, the BFF) declare their own
 * {@link SecurityFilterChain}; the default chain then backs off.
 */
@AutoConfiguration(beforeName = {
        "org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration",
        "org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration",
        "org.springframework.boot.security.oauth2.server.resource.autoconfigure.web.OAuth2ResourceServerWebSecurityAutoConfiguration",
        "org.springframework.boot.security.oauth2.client.autoconfigure.servlet.OAuth2ClientWebSecurityAutoConfiguration"
})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableMethodSecurity
public class TeamPulseSecurityAutoConfiguration {

    /** Authority prefix of client-credentials scopes reserved for service-to-service calls. */
    public static final String INTERNAL_SCOPE_PREFIX = "SCOPE_internal:";

    private static final Logger log = LoggerFactory.getLogger(TeamPulseSecurityAutoConfiguration.class);

    public TeamPulseSecurityAutoConfiguration() {
        log.info("TeamPulse role-permission mapping version {}", RolePermissions.MAPPING_VERSION);
    }

    @Bean("authz")
    @ConditionalOnMissingBean
    AuthorizationEvaluator authorizationEvaluator(ObjectProvider<NodeDirectory> nodeDirectory) {
        return new AuthorizationEvaluator(nodeDirectory);
    }

    @Bean
    SecurityProblemHandler securityProblemHandler() {
        return new SecurityProblemHandler();
    }

    @Bean
    @ConditionalOnMissingBean
    TeamPulseJwtConverter teamPulseJwtConverter() {
        return new TeamPulseJwtConverter();
    }

    @Bean
    @ConditionalOnMissingBean
    ProblemJsonAuthenticationEntryPoint problemJsonAuthenticationEntryPoint() {
        return new ProblemJsonAuthenticationEntryPoint();
    }

    @Bean
    @ConditionalOnMissingBean(SecurityFilterChain.class)
    SecurityFilterChain teamPulseResourceServerChain(HttpSecurity http, TeamPulseJwtConverter converter,
                                                     ProblemJsonAuthenticationEntryPoint problemWriter)
            throws Exception {
        applyResourceServerDefaults(http, converter, problemWriter);
        return http.build();
    }

    /**
     * The TeamPulse resource-server rules, reusable by services that declare their own chains
     * (identity-service combines them with its authorization-server chain).
     */
    public static HttpSecurity applyResourceServerDefaults(HttpSecurity http, TeamPulseJwtConverter converter,
                                                           ProblemJsonAuthenticationEntryPoint problemWriter)
            throws Exception {
        return http
                // Stateless bearer-token API: CSRF protection lives in the BFF, which owns the cookie session.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // The OpenAPI description of the public API (springdoc). Services are reachable only
                        // inside the VPC and web-bff never routes /v3/**, so this is not exposed to the internet.
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/internal/**").access(internalClientsOnly())
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint(problemWriter)
                        .accessDeniedHandler(problemWriter))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(problemWriter)
                        .accessDeniedHandler(problemWriter));
    }

    /**
     * Internal APIs accept only client-credentials tokens with an {@code internal:*} scope. User tokens are
     * rejected even if they somehow carried such a scope.
     */
    static AuthorizationManager<RequestAuthorizationContext> internalClientsOnly() {
        return (authenticationSupplier, context) -> {
            Authentication authentication = authenticationSupplier.get();
            boolean granted = authentication != null
                    && authentication.isAuthenticated()
                    && !(authentication instanceof TeamPulseAuthentication)
                    && authentication.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority() != null && a.getAuthority().startsWith(INTERNAL_SCOPE_PREFIX));
            return new AuthorizationDecision(granted);
        };
    }
}
