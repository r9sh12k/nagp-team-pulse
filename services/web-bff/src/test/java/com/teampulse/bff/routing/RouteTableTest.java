package com.teampulse.bff.routing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Every public API path of Backend.md §8.2 reaches its owning service; internal APIs never do. */
class RouteTableTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "/api/v1/me, identity",
            "/api/v1/org/tree, identity",
            "/api/v1/org/nodes/123/move, identity",
            "/api/v1/employees, identity",
            "/api/v1/employee-imports/42, identity",
            "/api/v1/role-assignments, identity",
            "/api/v1/audit-events, identity",
            "/api/v1/activity-types/STEPS, habit",
            "/api/v1/habits/abc, habit",
            "/api/v1/team-goals/abc/participants/me, habit",
            "/api/v1/activities, event-tracking",
            "/api/v1/me/activities, event-tracking",
            "/api/v1/me/progress, event-tracking",
            "/api/v1/me/streaks, event-tracking",
            "/api/v1/challenges/abc/leaderboard, challenge",
            "/api/v1/me/badges, challenge",
            "/api/v1/badge-definitions/publish, challenge",
            "/api/v1/me/insights/trends, insight",
            "/api/v1/insights/nodes/abc/children, insight",
            "/api/v1/me/notifications/abc/read, notification",
            "/api/v1/me/notification-preferences, notification"
    })
    void routesEveryCatalogPathToItsService(String path, String service) {
        assertThat(RouteTable.serviceFor(path)).contains(service);
    }

    @Test
    void neverRoutesInternalApis() {
        assertThat(RouteTable.serviceFor("/internal/v1/habits/abc")).isEmpty();
        assertThat(RouteTable.serviceFor("/internal/v1/org/nodes/abc")).isEmpty();
    }
}
