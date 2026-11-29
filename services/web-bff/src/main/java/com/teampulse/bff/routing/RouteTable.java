package com.teampulse.bff.routing;

import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Which service owns which public API path (Backend.md §8.2). Kept as data so a unit test can assert the
 * whole catalog. {@code /internal/**} is deliberately absent: internal APIs are never routed (P1.7).
 */
public final class RouteTable {

    /** Service name → path patterns; the first matching service wins. */
    public static final Map<String, List<String>> ROUTES = routes();

    private static final PathPatternParser PARSER = PathPatternParser.defaultInstance;

    private RouteTable() {
    }

    private static Map<String, List<String>> routes() {
        Map<String, List<String>> r = new LinkedHashMap<>();
        r.put("identity", List.of("/api/v1/me", "/api/v1/me/password", "/api/v1/org/**", "/api/v1/employees/**", "/api/v1/employees",
                "/api/v1/employee-imports/**", "/api/v1/employee-imports", "/api/v1/roles",
                "/api/v1/role-assignments/**", "/api/v1/role-assignments", "/api/v1/audit-events"));
        r.put("habit", List.of("/api/v1/activity-types/**", "/api/v1/activity-types", "/api/v1/habits/**",
                "/api/v1/habits", "/api/v1/team-goals/**", "/api/v1/team-goals"));
        r.put("event-tracking", List.of("/api/v1/activities/**", "/api/v1/activities", "/api/v1/me/activities",
                "/api/v1/me/streaks", "/api/v1/me/progress"));
        r.put("challenge", List.of("/api/v1/challenges/**", "/api/v1/challenges", "/api/v1/me/badges",
                "/api/v1/badge-definitions/**", "/api/v1/badge-definitions"));
        r.put("insight", List.of("/api/v1/me/insights/**", "/api/v1/insights/**"));
        r.put("notification", List.of("/api/v1/me/notifications/**", "/api/v1/me/notifications",
                "/api/v1/me/notification-preferences"));
        return Collections.unmodifiableMap(r); // insertion order = match order
    }

    /** The service owning {@code path}, if any. */
    public static Optional<String> serviceFor(String path) {
        PathContainer container = PathContainer.parsePath(path);
        for (Map.Entry<String, List<String>> entry : ROUTES.entrySet()) {
            for (String pattern : entry.getValue()) {
                PathPattern parsed = PARSER.parse(pattern);
                if (parsed.matches(container)) {
                    return Optional.of(entry.getKey());
                }
            }
        }
        return Optional.empty();
    }
}
