package com.teampulse.bff.routing;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.net.URI;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-user write rate limit (Backend.md §9.2: 60 writes/min/user) as a gateway filter. Fixed one-minute
 * windows per user and task; with ≥ 3 BFF tasks the effective limit is a small multiple, which is
 * acceptable for abuse protection (WAF rate rules guard the edge as well). Exceeding it answers
 * 429 + {@code Retry-After} as Problem Details.
 */
public class PerUserRateLimiter implements HandlerFilterFunction<ServerResponse, ServerResponse> {

    private final int writesPerMinute;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public PerUserRateLimiter(int writesPerMinute, Clock clock) {
        this.writesPerMinute = writesPerMinute;
        this.clock = clock;
    }

    @Override
    public ServerResponse filter(ServerRequest request, HandlerFunction<ServerResponse> next) throws Exception {
        if (HttpMethod.GET.equals(request.method()) || HttpMethod.HEAD.equals(request.method())) {
            return next.handle(request);
        }
        long minute = clock.millis() / 60_000;
        Window window = windows.compute(userKey(request), (k, w) -> w == null || w.minute() != minute ? new Window(minute) : w);
        if (window.count().incrementAndGet() > writesPerMinute) {
            long retryAfter = 60 - (clock.millis() / 1000) % 60;
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many changes in a short time; please retry shortly");
            problem.setType(URI.create("https://teampulse.example.com/problems/rate-limited"));
            return ServerResponse.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter))
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }
        return next.handle(request);
    }

    /**
     * The signed-in user; never a bucket shared by everyone. Without an authentication on this thread (the
     * filter misplaced inside an async wrapper, or a future unauthenticated write route) it falls back to the
     * HTTP session, then the client address. Old windows are discarded lazily: one entry per active key.
     */
    static String userKey(ServerRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            return "user:" + authentication.getName();
        }
        HttpSession session = request.servletRequest().getSession(false);
        if (session != null) {
            return "session:" + session.getId();
        }
        return "addr:" + request.servletRequest().getRemoteAddr();
    }

    private record Window(long minute, AtomicInteger count) {
        Window(long minute) {
            this(minute, new AtomicInteger());
        }
    }
}
