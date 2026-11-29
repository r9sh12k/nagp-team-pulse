package com.teampulse.security;

import com.teampulse.events.OrgPaths;

import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The authenticated employee as described by the access token claims {@code sub}, {@code org},
 * {@code home}, {@code grants} and {@code tz} (Backend.md §4.4).
 *
 * @param employeeId the subject; personal data endpoints ({@code /me/**}) derive the data subject from it
 * @param orgId      tenant discriminator (ADR-007)
 * @param homePath   path of the employee's home node, or {@code null} for unassigned employees
 * @param grants     access roles granted at nodes
 * @param timezone   IANA zone used to compute local dates
 */
public record TeamPulsePrincipal(UUID employeeId, UUID orgId, String homePath, List<Grant> grants, ZoneId timezone) {

    public TeamPulsePrincipal {
        Objects.requireNonNull(employeeId, "employeeId");
        Objects.requireNonNull(orgId, "orgId");
        grants = grants == null ? List.of() : List.copyOf(grants);
        timezone = timezone == null ? ZoneId.of("UTC") : timezone;
    }

    /** {@code true} if any grant both permits {@code permission} and covers {@code targetPath}. */
    public boolean hasPermissionOn(Permission permission, String targetPath) {
        return grants.stream().anyMatch(g -> g.permits(permission) && g.covers(targetPath));
    }

    /** {@code true} if any grant permits {@code permission}, wherever it is scoped. */
    public boolean hasPermissionAnywhere(Permission permission) {
        return grants.stream().anyMatch(g -> g.permits(permission));
    }

    /**
     * {@code true} if the employee's home node lies within {@code scopePath}; used for eligibility to
     * join team goals and challenges.
     */
    public boolean isHomedUnder(String scopePath) {
        return homePath != null && OrgPaths.isSameOrDescendant(homePath, scopePath);
    }
}
