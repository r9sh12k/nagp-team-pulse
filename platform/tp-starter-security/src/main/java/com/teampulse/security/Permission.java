package com.teampulse.security;

/**
 * Fine-grained capabilities checked by services. Roles map to permissions in {@link RolePermissions};
 * code checks permissions, never roles, so the mapping can evolve in one place.
 *
 * <p>There is intentionally <strong>no</strong> permission to view another person's wellness data
 * (privacy rule P5).
 */
public enum Permission {
    /** Create, update and archive team goals for a node. */
    TEAM_GOAL_MANAGE,
    /** Create, publish and cancel challenges scoped to a node. */
    CHALLENGE_MANAGE,
    /** View aggregated (k-anonymous) trends of a node. */
    INSIGHT_VIEW_AGGREGATES,
    /** Manage the activity type catalog. */
    CATALOG_MANAGE,
    /** Manage badge definitions and publish badge rules. */
    BADGE_MANAGE,
    /** Manage hierarchy, employees and role grants. */
    ORG_MANAGE,
    /** Read the audit trail. */
    AUDIT_VIEW,
    /** Operational tooling (DLQ redrive, replay, flags) without business data access. */
    OPS_TOOLING
}
