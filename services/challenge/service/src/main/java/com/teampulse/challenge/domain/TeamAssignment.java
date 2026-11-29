package com.teampulse.challenge.domain;

import com.teampulse.events.OrgPaths;
import com.teampulse.security.NodeType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The team an employee competes for: the ancestor of their home node at the challenge's team level
 * (ADR-003). Paths have exactly one segment per level (ORG/BU/ACCOUNT/PROJECT), so the ancestor at a
 * level is simply a prefix of the home path.
 *
 * @param nodeId id of the team node
 * @param path   path of the team node
 */
public record TeamAssignment(UUID nodeId, String path) {

    /**
     * @return the team, or empty if the employee is homed above the team level (e.g. bench staff homed at
     *         a BU in a project-level challenge)
     */
    public static Optional<TeamAssignment> resolve(String homePath, NodeType teamLevel) {
        List<UUID> ids = OrgPaths.nodeIds(homePath);
        int depth = teamLevel.ordinal() + 1;
        if (ids.size() < depth) {
            return Optional.empty();
        }
        StringBuilder path = new StringBuilder();
        for (UUID id : ids.subList(0, depth)) {
            path.append('/').append(id);
        }
        return Optional.of(new TeamAssignment(ids.get(depth - 1), path.toString()));
    }
}
