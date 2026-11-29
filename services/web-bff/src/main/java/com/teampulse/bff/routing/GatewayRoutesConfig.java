package com.teampulse.bff.routing;

import org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions;
import org.springframework.cloud.gateway.server.mvc.filter.CircuitBreakerFilterFunctions;
import org.springframework.cloud.gateway.server.mvc.filter.RetryFilterFunctions;
import org.springframework.cloud.gateway.server.mvc.filter.TokenRelayFilterFunctions;
import org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions;
import org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions;
import org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Relay routes {@code /api/**} → services (P1.7). Per route, in order:
 * <ol>
 *   <li>per-user write rate limit;</li>
 *   <li>circuit breaker (Resilience4j defaults of §9.2) with a Problem Details 503 fallback;</li>
 *   <li>retries for idempotent GETs only (2 retries, exponential backoff);</li>
 *   <li>token relay: {@code Authorization: Bearer <access token>} from the session's authorized client;</li>
 *   <li>the browser's {@code Cookie} header is stripped — services never see the session.</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@Profile("!migrate")
public class GatewayRoutesConfig {

    @Bean
    PerUserRateLimiter perUserRateLimiter(BffProperties properties) {
        return new PerUserRateLimiter(properties.writesPerMinute(), Clock.systemUTC());
    }

    @Bean
    RouterFunction<ServerResponse> apiRoutes(BffProperties properties, PerUserRateLimiter rateLimiter) {
        RouterFunction<ServerResponse> routes = null;
        for (Map.Entry<String, List<String>> entry : RouteTable.ROUTES.entrySet()) {
            String service = entry.getKey();
            URI target = properties.services().get(service);
            RouterFunction<ServerResponse> route = GatewayRouterFunctions.route(service)
                    .route(GatewayRequestPredicates.path(entry.getValue().toArray(String[]::new)), HandlerFunctions.http())
                    // Outermost, on the request thread: the circuit breaker's time limiter runs the inner chain on
                    // a worker thread where the (thread-local) security context is empty — a limiter placed inside
                    // it counted every user's writes in one shared "anonymous" bucket. Also, retries are not
                    // counted twice here.
                    .filter(rateLimiter)
                    .before(BeforeFilterFunctions.uri(target))
                    .before(BeforeFilterFunctions.removeRequestHeader(HttpHeaders.COOKIE))
                    .filter(TokenRelayFilterFunctions.tokenRelay())
                    .filter(RetryFilterFunctions.retry(config -> config
                            .setRetries(2)
                            .setMethods(Set.of(HttpMethod.GET))
                            .setBackoff(Duration.ofMillis(200), Duration.ofSeconds(1), 2)))
                    .filter(CircuitBreakerFilterFunctions.circuitBreaker(service, URI.create("forward:/bff/fallback/" + service)))
                    .build();
            routes = routes == null ? route : routes.and(route);
        }
        return routes;
    }
}
