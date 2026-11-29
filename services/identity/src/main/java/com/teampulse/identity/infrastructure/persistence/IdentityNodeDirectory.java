package com.teampulse.identity.infrastructure.persistence;

import com.teampulse.identity.domain.org.NodeStatus;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.security.NodeDirectory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * In identity-service the hierarchy is the system of record, so scope checks read it directly
 * (other services use a projection fed by {@code OrgNode*} events).
 */
@Component
public class IdentityNodeDirectory implements NodeDirectory {

    private final OrgNodeRepository nodes;

    public IdentityNodeDirectory(OrgNodeRepository nodes) {
        this.nodes = nodes;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> currentPath(UUID nodeId) {
        return nodes.findByIdAndStatus(nodeId, NodeStatus.ACTIVE).map(OrgNode::getPath);
    }
}
