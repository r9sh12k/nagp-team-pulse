package com.teampulse.security;

import java.util.Set;

/**
 * Access roles (Backend.md §4.3). Every role except {@link #EMPLOYEE} is granted <em>at a node</em>
 * and covers that node's subtree; {@link #EMPLOYEE} is implicit for every active employee.
 *
 * <p>Not to be confused with <em>project roles</em> (DEVELOPER, QA, PM ...), which are informational
 * attributes of a membership and never used for access decisions.
 */
public enum Role {

    EMPLOYEE(Set.of()),
    TEAM_LEAD(Set.of(NodeType.PROJECT)),
    MANAGER(Set.of(NodeType.PROJECT, NodeType.ACCOUNT, NodeType.BU)),
    WELLNESS_ADMIN(Set.of(NodeType.BU, NodeType.ORG)),
    ORG_ADMIN(Set.of(NodeType.ORG)),
    SUPPORT_OPS(Set.of(NodeType.ORG));

    private final Set<NodeType> allowedScopeTypes;

    Role(Set<NodeType> allowedScopeTypes) {
        this.allowedScopeTypes = allowedScopeTypes;
    }

    /** Node types at which this role may be granted; empty for the implicit {@link #EMPLOYEE} role. */
    public Set<NodeType> allowedScopeTypes() {
        return allowedScopeTypes;
    }

    /** {@code true} if the role may be granted at a node of the given type. */
    public boolean grantableAt(NodeType nodeType) {
        return allowedScopeTypes.contains(nodeType);
    }
}
