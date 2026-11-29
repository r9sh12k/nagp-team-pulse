package com.teampulse.bff.api;

import com.teampulse.bff.routing.BffProperties;
import com.teampulse.web.error.ApiExceptions.DependencyUnavailableException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.util.List;

/**
 * BFF endpoints (Backend.md §8.2): login entry point, {@code /bff/me} for role-based navigation, and the
 * circuit-breaker fallback.
 */
@RestController
@RequestMapping("/bff")
@Profile("!migrate")
public class BffController {

    static final String REGISTRATION = "teampulse";

    private final RestClient identity;

    public BffController(RestClient.Builder builder, BffProperties properties) {
        this.identity = builder.baseUrl(properties.services().get("identity").toString()).build();
    }

    /** Starts the OIDC login (the SPA navigates here; identity-service shows its email + password page). */
    @GetMapping("/login")
    public ResponseEntity<Void> login() {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create("/bff/oauth2/authorization/" + REGISTRATION)).build();
    }

    /**
     * Profile + grants from identity-service, plus the CSRF token so the SPA can send its first write.
     * The access token is used server-side only and never returned.
     */
    @GetMapping(value = "/me", produces = MediaType.APPLICATION_JSON_VALUE)
    public MeResponse me(@RegisteredOAuth2AuthorizedClient(REGISTRATION) OAuth2AuthorizedClient client, CsrfToken csrf) {
        try {
            Profile profile = identity.get().uri("/api/v1/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + client.getAccessToken().getTokenValue())
                    .retrieve()
                    .body(Profile.class);
            return new MeResponse(profile, csrf.getHeaderName(), csrf.getToken());
        } catch (RestClientException ex) {
            throw new DependencyUnavailableException("identity-service", 5, ex);
        }
    }

    /** Circuit-breaker fallback: a Problem Details 503 with Retry-After within the route timeout. */
    @RequestMapping("/fallback/{service}")
    public ResponseEntity<ProblemDetail> fallback(@PathVariable String service) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The " + service + " service is temporarily unavailable");
        problem.setType(URI.create("https://teampulse.example.com/problems/dependency-unavailable"));
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "5").body(problem);
    }

    /** Identity's {@code /api/v1/me} response. */
    public record Profile(String id, String displayName, String email, String homePath, List<String> grants,
                          String timezone) {
    }

    /** What the SPA needs to build role-based navigation and to send CSRF-protected writes. */
    public record MeResponse(Profile profile, String csrfHeaderName, String csrfToken) {
    }
}
