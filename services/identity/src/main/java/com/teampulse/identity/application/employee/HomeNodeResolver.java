package com.teampulse.identity.application.employee;

import com.teampulse.identity.domain.employee.NodeMembership;
import com.teampulse.identity.infrastructure.persistence.NodeMembershipRepository;
import com.teampulse.identity.infrastructure.persistence.OrgNodeRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves an employee's home node — the node of the active primary membership — and its
 * <em>current</em> path (paths change when nodes move, so they are never copied onto the employee).
 */
@Component
public class HomeNodeResolver {

    private final NodeMembershipRepository memberships;
    private final OrgNodeRepository nodes;

    public HomeNodeResolver(NodeMembershipRepository memberships, OrgNodeRepository nodes) {
        this.memberships = memberships;
        this.nodes = nodes;
    }

    public Optional<HomeNode> homeOf(UUID employeeId) {
        return memberships.findActivePrimary(employeeId)
                .map(NodeMembership::getNodeId)
                .flatMap(nodes::findById)
                .map(node -> new HomeNode(node.getId(), node.getPath()));
    }

    /** Path of the employee's home node, or {@code null} when unassigned. */
    public String homePathOf(UUID employeeId) {
        return homeOf(employeeId).map(HomeNode::path).orElse(null);
    }

    /** Node id + path of a home node. */
    public record HomeNode(UUID nodeId, String path) {
    }
}
