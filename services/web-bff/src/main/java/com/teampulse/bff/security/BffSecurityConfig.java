package com.teampulse.bff.security;

import com.teampulse.bff.routing.BffProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * BFF security (ADR-005, P1.7):
 * <ul>
 *   <li>OIDC login against identity-service as a confidential client (authorization code + PKCE,
 *       refresh-token rotation); tokens stay in the server-side session;</li>
 *   <li>session cookie {@code __Host-tp_session} — Secure, HttpOnly, SameSite=Strict (application.yml);</li>
 *   <li>CSRF with cookie-to-header: the SPA echoes the {@code XSRF-TOKEN} cookie in {@code X-XSRF-TOKEN};</li>
 *   <li>API calls without a session get 401 (no redirect for XHR); {@code /internal/**} is never served.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@Profile("!migrate")
public class BffSecurityConfig {

    @Bean
    SecurityFilterChain bffChain(HttpSecurity http, ClientRegistrationRepository registrations,
                                 BffProperties properties) throws Exception {
        OidcClientInitiatedLogoutSuccessHandler logoutSuccess = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        logoutSuccess.setPostLogoutRedirectUri(properties.publicOrigin() + "/");

        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null); // load the token on every request so the cookie is always set

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/bff/login", "/bff/fallback/**").permitAll()
                        .requestMatchers("/internal/**").denyAll()
                        .anyRequest().authenticated())
                .oauth2Login(login -> login
                        .authorizationEndpoint(ae -> ae.baseUri("/bff/oauth2/authorization"))
                        .redirectionEndpoint(re -> re.baseUri("/bff/login/oauth2/code/*"))
                        .defaultSuccessUrl(properties.publicOrigin() + "/", true))
                .oauth2Client(client -> { })
                .logout(logout -> logout
                        .logoutUrl("/bff/logout") // POST only, CSRF-protected
                        .logoutSuccessHandler(logoutSuccess))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(csrfHandler))
                .exceptionHandling(ex -> ex
                        .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                                PathPatternRequestMatcher.withDefaults().matcher("/api/**"))
                        .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.NOT_FOUND),
                                PathPatternRequestMatcher.withDefaults().matcher("/internal/**")));
        return http.build();
    }
}
