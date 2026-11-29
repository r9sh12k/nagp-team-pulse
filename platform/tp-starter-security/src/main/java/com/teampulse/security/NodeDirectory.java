package com.teampulse.security;

import java.util.Optional;
import java.util.UUID;

/**
 * Port to a service's local directory of organization nodes (projected from {@code OrgNode*} events,
 * or the system of record in identity-service). Scope checks resolve the target node's
 * <em>current</em> path through it (Backend.md §4.5).
 */
@FunctionalInterface
public interface NodeDirectory {

    /** Current materialized path of an active node, or empty if the node is unknown or archived. */
    Optional<String> currentPath(UUID nodeId);
}
