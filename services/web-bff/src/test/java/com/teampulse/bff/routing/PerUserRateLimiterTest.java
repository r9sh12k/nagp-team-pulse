package com.teampulse.bff.routing;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 60 writes/min/user (Backend.md §9.2); reads are never limited here. */
class PerUserRateLimiterTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-25T10:00:10Z"), ZoneOffset.UTC);
    private final PerUserRateLimiter limiter = new PerUserRateLimiter(3, clock);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void limitsWritesPerUserAndAnswers429WithRetryAfter() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("alice", "n/a"));

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.filter(request("POST"), r -> ServerResponse.ok().build()).statusCode()).isEqualTo(HttpStatus.OK);
        }
        ServerResponse limited = limiter.filter(request("POST"), r -> ServerResponse.ok().build());

        assertThat(limited.statusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(limited.headers().getFirst("Retry-After")).isEqualTo("50");
    }

    @Test
    void oneUsersBurstDoesNotLimitAnotherUser() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("alice", "n/a", "ROLE_USER"));
        for (int i = 0; i < 4; i++) {
            limiter.filter(request("POST"), r -> ServerResponse.ok().build());
        }
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("bob", "n/a", "ROLE_USER"));

        assertThat(limiter.filter(request("POST"), r -> ServerResponse.ok().build()).statusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void withoutAnAuthenticationOnTheThreadEachSessionGetsItsOwnBucket() throws Exception {
        // Regression: the limiter used to run on the circuit breaker's worker thread, see no authentication
        // and put every user into one shared "anonymous" bucket.
        MockHttpServletRequest alice = new MockHttpServletRequest("POST", "/api/v1/activities");
        alice.setSession(new MockHttpSession(null, "alice-session"));
        MockHttpServletRequest bob = new MockHttpServletRequest("POST", "/api/v1/activities");
        bob.setSession(new MockHttpSession(null, "bob-session"));
        for (int i = 0; i < 4; i++) {
            limiter.filter(ServerRequest.create(alice, List.of()), r -> ServerResponse.ok().build());
        }

        assertThat(limiter.filter(ServerRequest.create(bob, List.of()), r -> ServerResponse.ok().build()).statusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void readsAreNotLimited() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("bob", "n/a"));
        for (int i = 0; i < 10; i++) {
            assertThat(limiter.filter(request("GET"), r -> ServerResponse.ok().build()).statusCode()).isEqualTo(HttpStatus.OK);
        }
    }

    private static ServerRequest request(String method) {
        return ServerRequest.create(new MockHttpServletRequest(method, "/api/v1/activities"), List.of());
    }
}
