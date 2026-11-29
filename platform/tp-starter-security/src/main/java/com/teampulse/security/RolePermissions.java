package com.teampulse.security;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Static, versioned role → permission mapping (ADR-004). Changing it requires a release of this
 * starter; the version is logged at start-up so operators can tell which mapping a service runs.
 *
 * <p>{@code ORG_ADMIN} deliberately has no insight access (separation of duties, Backend.md §4.3).
 */
public final class RolePermissions {

    /** Bump whenever the mapping below changes. */
    public static final int MAPPING_VERSION = 1;

    private static final Map<Role, Set<Permission>> MAPPING = new EnumMap<>(Role.class);

    static {
        MAPPING.put(Role.EMPLOYEE, EnumSet.noneOf(Permission.class));
        MAPPING.put(Role.TEAM_LEAD, EnumSet.of(
                Permission.TEAM_GOAL_MANAGE, Permission.CHALLENGE_MANAGE, Permission.INSIGHT_VIEW_AGGREGATES));
        MAPPING.put(Role.MANAGER, EnumSet.of(
                Permission.TEAM_GOAL_MANAGE, Permission.CHALLENGE_MANAGE, Permission.INSIGHT_VIEW_AGGREGATES));
        MAPPING.put(Role.WELLNESS_ADMIN, EnumSet.of(
                Permission.TEAM_GOAL_MANAGE, Permission.CHALLENGE_MANAGE, Permission.INSIGHT_VIEW_AGGREGATES,
                Permission.CATALOG_MANAGE, Permission.BADGE_MANAGE));
        MAPPING.put(Role.ORG_ADMIN, EnumSet.of(Permission.ORG_MANAGE, Permission.AUDIT_VIEW));
        MAPPING.put(Role.SUPPORT_OPS, EnumSet.of(Permission.OPS_TOOLING));
    }

    private RolePermissions() {
    }

    /** Permissions granted by a role (never {@code null}). */
    public static Set<Permission> of(Role role) {
        return Set.copyOf(MAPPING.get(role));
    }

    /** {@code true} if {@code role} grants {@code permission}. */
    public static boolean permits(Role role, Permission permission) {
        return MAPPING.get(role).contains(permission);
    }
}
