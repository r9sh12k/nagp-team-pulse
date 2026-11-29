package com.teampulse.identity.application.org;

import com.teampulse.events.IdentityEvents.OrgNodeArchived;
import com.teampulse.events.IdentityEvents.OrgNodeCreated;
import com.teampulse.events.IdentityEvents.OrgNodeMoved;
import com.teampulse.events.IdentityEvents.OrgNodeUpdated;
import com.teampulse.events.OrgPaths;
import com.teampulse.identity.application.audit.AuditTrail;
import com.teampulse.identity.domain.org.Account;
import com.teampulse.identity.domain.org.BusinessUnit;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.identity.domain.org.Project;
import com.teampulse.identity.infrastructure.persistence.NodeMembershipRepository;
import com.teampulse.identity.infrastructure.persistence.OrgNodeRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.security.AuthorizationEvaluator;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.NodeType;
import com.teampulse.security.Permission;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.etag.ETags;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Use cases of the organization hierarchy (P1.1): create, rename, move with subtree path rewrite,
 * archive with optional cascade, and tree browsing. Every mutation is audited and published through
 * the outbox in the same transaction.
 */
@Service
@Transactional
public class OrgHierarchyService {

    private static final Logger log = LoggerFactory.getLogger(OrgHierarchyService.class);
    private static final int MAX_TREE_DEPTH = 4;

    private final OrgNodeRepository nodes;
    private final NodeMembershipRepository memberships;
    private final AuthorizationEvaluator authz;
    private final OutboxWriter outbox;
    private final AuditTrail audit;

    public OrgHierarchyService(OrgNodeRepository nodes, NodeMembershipRepository memberships,
                               AuthorizationEvaluator authz, OutboxWriter outbox, AuditTrail audit) {
        this.nodes = nodes;
        this.memberships = memberships;
        this.authz = authz;
        this.outbox = outbox;
        this.audit = audit;
    }

    public OrgNodeView createNode(OrgCommands.CreateNode cmd) {
        authz.requireOrForbidden(Permission.ORG_MANAGE, cmd.parentId());
        OrgNode parent = requireNode(cmd.parentId());

        OrgNode node = switch (cmd.nodeType()) {
            case BU -> new BusinessUnit(parent, cmd.code(), cmd.name(), cmd.costCentre());
            case ACCOUNT -> new Account(parent, cmd.code(), cmd.name(), cmd.clientName());
            case PROJECT -> new Project(parent, cmd.code(), cmd.name(), cmd.startDate(), cmd.endDate());
            case ORG -> throw new InvalidRequestException("nodeType", "Organizations are created by bootstrap only");
        };
        nodes.save(node);

        outbox.append(new OrgNodeCreated(node.getId(), node.nodeType().name(), parent.getId(), node.getCode(),
                node.getName(), node.getPath()));
        audit.record("ORG_NODE_CREATED", "ORG_NODE", node.getId(), Map.of("nodeType", node.nodeType(),
                "parentId", parent.getId()));
        return OrgNodeView.of(node);
    }

    public OrgNodeView updateNode(UUID nodeId, long expectedVersion, OrgCommands.UpdateNode cmd) {
        authz.requireOrForbidden(Permission.ORG_MANAGE, nodeId);
        OrgNode node = requireNode(nodeId);
        ETags.verify(expectedVersion, node.getVersion());

        List<String> changed = new ArrayList<>();
        if (cmd.name() != null) {
            node.rename(cmd.name());
            changed.add("name");
        }
        applyLevelAttributes(node, cmd, changed);
        nodes.flush();

        outbox.append(new OrgNodeUpdated(node.getId(), node.nodeType().name(), node.getName(), node.getPath(),
                node.getStatus().name()));
        audit.record("ORG_NODE_UPDATED", "ORG_NODE", node.getId(), Map.of("changed", changed));
        return OrgNodeView.of(node);
    }

    /**
     * Moves an Account or Project (with its subtree) under a new parent of the correct level. The node's
     * path and all descendant paths are rewritten in one transaction (invariant I3).
     */
    public OrgNodeView moveNode(UUID nodeId, long expectedVersion, UUID newParentId) {
        authz.requireOrForbidden(Permission.ORG_MANAGE, nodeId);
        authz.requireOrForbidden(Permission.ORG_MANAGE, newParentId);
        OrgNode node = requireNode(nodeId);
        ETags.verify(expectedVersion, node.getVersion());
        OrgNode newParent = requireNode(newParentId);

        String oldPath = node.moveUnder(newParent);
        String newPath = node.getPath();
        nodes.saveAndFlush(node);
        int descendants = nodes.rebaseSubtree(node.getOrgId(), oldPath, newPath);
        log.info("Moved node {} with {} descendants", nodeId, descendants);

        outbox.append(new OrgNodeMoved(nodeId, node.nodeType().name(), oldPath, newPath));
        audit.record("ORG_NODE_MOVED", "ORG_NODE", nodeId, Map.of("newParentId", newParentId,
                "descendants", descendants));
        return OrgNodeView.of(requireNode(nodeId));
    }

    /**
     * Archives a node. Without {@code cascade} the node must have no active children and no active members
     * (invariant I4); with {@code cascade} its whole active subtree is archived.
     */
    public OrgNodeView archiveNode(UUID nodeId, boolean cascade) {
        authz.requireOrForbidden(Permission.ORG_MANAGE, nodeId);
        OrgNode node = requireNode(nodeId);
        if (node.nodeType() == NodeType.ORG) {
            throw new ConflictException("An organization cannot be archived through the API");
        }
        boolean hasChildren = nodes.hasActiveDescendants(node.getPath());
        boolean hasMembers = memberships.hasActiveMembersInSubtree(node.getPath());
        if (!cascade && (hasChildren || hasMembers)) {
            throw new ConflictException("Node has active children or members; archive with cascade=true");
        }

        List<OrgNode> toArchive = nodes.findSubtree(node.getPath()).stream().filter(OrgNode::isActive).toList();
        for (OrgNode target : toArchive) {
            target.archive();
            outbox.append(new OrgNodeArchived(target.getId(), target.nodeType().name(), target.getPath()));
        }
        audit.record("ORG_NODE_ARCHIVED", "ORG_NODE", nodeId, Map.of("cascade", cascade,
                "archivedNodes", toArchive.size()));
        return OrgNodeView.of(node);
    }

    @Transactional(readOnly = true)
    public OrgNodeView getNode(UUID nodeId) {
        return OrgNodeView.of(nodes.findById(nodeId).orElseThrow(() -> ResourceNotFoundException.of("Node", nodeId)));
    }

    /**
     * Returns the tree under {@code rootId} (default: the caller's organization) down to {@code depth}
     * levels below the root.
     */
    @Transactional(readOnly = true)
    public OrgTreeNode tree(UUID rootId, Integer depth) {
        int maxDepth = depth == null ? MAX_TREE_DEPTH : depth;
        if (maxDepth < 0 || maxDepth > MAX_TREE_DEPTH) {
            throw new InvalidRequestException("depth", "depth must be between 0 and " + MAX_TREE_DEPTH);
        }
        UUID effectiveRoot = rootId != null ? rootId : CurrentUser.require().orgId();
        OrgNode root = nodes.findById(effectiveRoot)
                .orElseThrow(() -> ResourceNotFoundException.of("Node", effectiveRoot));
        int rootDepth = OrgPaths.nodeIds(root.getPath()).size();

        Map<UUID, List<OrgNode>> childrenByParent = new LinkedHashMap<>();
        for (OrgNode n : nodes.findSubtree(root.getPath())) {
            int relativeDepth = OrgPaths.nodeIds(n.getPath()).size() - rootDepth;
            if (relativeDepth > 0 && relativeDepth <= maxDepth) {
                childrenByParent.computeIfAbsent(n.getParentId(), k -> new ArrayList<>()).add(n);
            }
        }
        return toTree(root, childrenByParent);
    }

    private static OrgTreeNode toTree(OrgNode node, Map<UUID, List<OrgNode>> childrenByParent) {
        List<OrgTreeNode> children = childrenByParent.getOrDefault(node.getId(), List.of()).stream()
                .map(child -> toTree(child, childrenByParent))
                .toList();
        return new OrgTreeNode(node.getId(), node.nodeType(), node.getCode(), node.getName(),
                node.getStatus().name(), children);
    }

    private static void applyLevelAttributes(OrgNode node, OrgCommands.UpdateNode cmd, List<String> changed) {
        if (node instanceof BusinessUnit bu && cmd.costCentre() != null) {
            bu.changeCostCentre(cmd.costCentre());
            changed.add("costCentre");
        }
        if (node instanceof Account account && cmd.clientName() != null) {
            account.changeClientName(cmd.clientName());
            changed.add("clientName");
        }
        if (node instanceof Project project && (cmd.startDate() != null || cmd.endDate() != null)) {
            project.changeDates(cmd.startDate() != null ? cmd.startDate() : project.getStartDate(),
                    cmd.endDate() != null ? cmd.endDate() : project.getEndDate());
            changed.add("dates");
        }
    }

    private OrgNode requireNode(UUID nodeId) {
        return nodes.findById(nodeId).orElseThrow(() -> ResourceNotFoundException.of("Node", nodeId));
    }
}
