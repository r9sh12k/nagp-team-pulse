package com.teampulse.identity.infrastructure.auth;

import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.teampulse.identity.application.auth.CredentialService;
import com.teampulse.identity.application.auth.TokenClaimsService;
import com.teampulse.security.ProblemJsonAuthenticationEntryPoint;
import com.teampulse.security.TeamPulseJwtConverter;
import com.teampulse.security.TeamPulseSecurityAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

import java.time.Clock;
import java.util.List;

/**
 * Spring Security 7 Authorization Server embedded in identity-service (ADR-005).
 *
 * <p>Three filter chains, most specific first:
 * <ol>
 *   <li>Authorization Server protocol endpoints (authorize, token, JWKS, revoke, OIDC) under {@code /auth};</li>
 *   <li>sign-in under {@code /auth}: email + password on identity-service's own login page;</li>
 *   <li>the resource-server API ({@code /api/**}, {@code /internal/**}) with the platform defaults.</li>
 * </ol>
 * The issuer is the public origin and every endpoint path starts with {@code /auth}, which is the only
 * prefix CloudFront/ALB route to this service (ADR-009).
 */
@Configuration(proxyBeanMethods = false)
@Profile("!migrate")
public class AuthorizationServerConfig {

    static final String LOGIN_PAGE = "/auth/login";

    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerChain(HttpSecurity http) throws Exception {
        http
                .oauth2AuthorizationServer(server -> {
                    http.securityMatcher(server.getEndpointsMatcher());
                    server.oidc(Customizer.withDefaults());
                })
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                // Browser requests without a session are sent to the login page.
                .exceptionHandling(ex -> ex.defaultAuthenticationEntryPointFor(
                        new LoginUrlAuthenticationEntryPoint(LOGIN_PAGE), new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain loginChain(HttpSecurity http, CredentialService credentials, Clock clock) throws Exception {
        // Not a bean on purpose: an AuthenticationProvider bean also joins the global AuthenticationManager, which
        // this chain falls back to after a failure — every wrong password would be checked (and counted) twice.
        PasswordAuthenticationProvider passwords = new PasswordAuthenticationProvider(credentials, clock);
        http
                .securityMatcher("/auth/**")
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(LOGIN_PAGE, "/auth/assets/**").permitAll()
                        .anyRequest().authenticated())
                // Email + password on identity-service's own page; on success the saved /auth/oauth2/authorize
                // request resumes and the BFF gets its authorization code.
                .formLogin(form -> form
                        .loginPage(LOGIN_PAGE)
                        .loginProcessingUrl(LOGIN_PAGE)
                        .usernameParameter("email")
                        .passwordParameter("password")
                        .failureHandler(new LoginFailureHandler())
                        .permitAll())
                .authenticationProvider(passwords)
                .logout(logout -> logout.logoutUrl("/auth/logout").logoutSuccessUrl(LOGIN_PAGE + "?logout"));
        return http.build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain apiChain(HttpSecurity http, TeamPulseJwtConverter converter,
                                 ProblemJsonAuthenticationEntryPoint problemWriter) throws Exception {
        http.securityMatcher("/api/**", "/internal/**", "/actuator/**");
        TeamPulseSecurityAutoConfiguration.applyResourceServerDefaults(http, converter, problemWriter);
        return http.build();
    }

    @Bean
    AuthorizationServerSettings authorizationServerSettings(AuthProperties properties) {
        return AuthorizationServerSettings.builder()
                .issuer(properties.issuer())
                .authorizationEndpoint("/auth/oauth2/authorize")
                .tokenEndpoint("/auth/oauth2/token")
                .tokenRevocationEndpoint("/auth/oauth2/revoke")
                .tokenIntrospectionEndpoint("/auth/oauth2/introspect")
                .jwkSetEndpoint("/auth/oauth2/jwks")
                .oidcUserInfoEndpoint("/auth/userinfo")
                .oidcLogoutEndpoint("/auth/connect/logout")
                .build();
    }

    @Bean
    SigningKeys signingKeys(AuthProperties properties) {
        return SigningKeys.load(properties);
    }

    @Bean
    JWKSource<SecurityContext> jwkSource(SigningKeys keys) {
        return new ImmutableJWKSet<>(keys.keys());
    }

    /**
     * Decoder for identity's own resource-server chain: validates signature, expiry, issuer and audience
     * exactly like every other service (P1.5).
     */
    @Bean
    JwtDecoder jwtDecoder(SigningKeys keys, AuthProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(new ImmutableJWKSet<>(keys.keys().toPublicJWKSet()))
                .build();
        OAuth2TokenValidator<Jwt> audience = new JwtClaimValidator<List<String>>("aud",
                aud -> aud != null && aud.contains(properties.audience()));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.issuer()), audience));
        return decoder;
    }

    @Bean
    OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer(TokenClaimsService claims, AuthProperties properties,
                                                              SigningKeys keys) {
        return new TeamPulseTokenCustomizer(claims, properties.audience(), keys.activeKeyId());
    }

    @Bean
    RegisteredClientRepository registeredClientRepository(JdbcOperations jdbc) {
        return new JdbcRegisteredClientRepository(jdbc);
    }

    @Bean
    OAuth2AuthorizationService authorizationService(JdbcOperations jdbc, RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationService(jdbc, clients);
    }

    @Bean
    OAuth2AuthorizationConsentService authorizationConsentService(JdbcOperations jdbc,
                                                                  RegisteredClientRepository clients) {
        return new JdbcOAuth2AuthorizationConsentService(jdbc, clients);
    }

    @Bean
    RegisteredClientsInitializer registeredClientsInitializer(RegisteredClientRepository clients,
                                                              PasswordEncoder encoder, AuthProperties properties) {
        return new RegisteredClientsInitializer(clients, encoder, properties);
    }
}
