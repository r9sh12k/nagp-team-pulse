package com.teampulse.identity.domain.org;

import com.teampulse.events.OrgPaths;
import com.teampulse.persistence.BaseEntity;
import com.teampulse.security.NodeType;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

/**
 * A node of the organization hierarchy (ADR-002). The root class represents the ORG level; BU, Account
 * and Project extend it with level-specific attributes (class-table inheritance, {@code JOINED}).
 *
 * <p>Invariants enforced here <em>and</em> by the database (I1-I3):
 * <ul>
 *   <li>a node's parent is exactly one level up;</li>
 *   <li>{@code path} = parent path + {@code /} + id;</li>
 *   <li>ids are immutable; codes are unique among siblings (DB constraint).</li>
 * </ul>
 */
@Entity
@Table(name = "org_node")
@Inheritance(strategy = InheritanceType.JOINED)
@DiscriminatorColumn(name = "node_type", discriminatorType = DiscriminatorType.STRING, length = 10)
@DiscriminatorValue("ORG")
public class OrgNode extends BaseEntity {

    @Column(name = "parent_id")
    private UUID parentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "parent_type", length = 10)
    private NodeType parentType;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "path", nullable = false)
    private String path;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private NodeStatus status = NodeStatus.ACTIVE;

    protected OrgNode() {
        // for JPA
    }

    /** Creates an organization (root) node; its id doubles as the tenant id (ADR-007). */
    public static OrgNode organization(UUID orgId, String code, String name) {
        OrgNode org = new OrgNode(orgId);
        org.code = requireCode(code);
        org.name = requireName(name);
        org.path = OrgPaths.child(null, orgId);
        return org;
    }

    private OrgNode(UUID id) {
        super(id);
    }

    /** Constructor for child levels: validates the parent level and derives the path. */
    protected OrgNode(OrgNode parent, String code, String name, NodeType ownType) {
        Objects.requireNonNull(parent, "parent");
        if (parent.nodeType() != ownType.parentType()) {
            throw new InvalidRequestException("parentId",
                    "A " + ownType + " must be created under a " + ownType.parentType() + ", not a " + parent.nodeType());
        }
        parent.requireActive();
        this.parentId = parent.getId();
        this.parentType = parent.nodeType();
        this.code = requireCode(code);
        this.name = requireName(name);
        this.path = OrgPaths.child(parent.path, getId());
    }

    /** Hierarchy level of this node. */
    public NodeType nodeType() {
        return NodeType.ORG;
    }

    public void rename(String newName) {
        requireActive();
        this.name = requireName(newName);
    }

    /**
     * Re-parents this node. Only the node's own path changes here; descendants are rewritten by a
     * set-based statement in the same transaction (see {@code OrgNodeRepository#rebaseSubtree}).
     *
     * @return the path before the move
     */
    public String moveUnder(OrgNode newParent) {
        requireActive();
        if (nodeType() == NodeType.ORG) {
            throw new ConflictException("An organization cannot be moved");
        }
        if (newParent.nodeType() != nodeType().parentType()) {
            throw new InvalidRequestException("newParentId",
                    "A " + nodeType() + " can only be moved under a " + nodeType().parentType());
        }
        newParent.requireActive();
        if (OrgPaths.isSameOrDescendant(newParent.path, path)) {
            throw new InvalidRequestException("newParentId", "A node cannot be moved into its own subtree");
        }
        String oldPath = path;
        this.parentId = newParent.getId();
        this.path = OrgPaths.child(newParent.path, getId());
        return oldPath;
    }

    public void archive() {
        requireActive();
        this.status = NodeStatus.ARCHIVED;
    }

    public boolean isActive() {
        return status == NodeStatus.ACTIVE;
    }

    private void requireActive() {
        if (!isActive()) {
            throw new ConflictException("Node " + getId() + " is archived");
        }
    }

    private static String requireCode(String code) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{1,40}")) {
            throw new InvalidRequestException("code", "code must be 1-40 characters of [A-Za-z0-9_-]");
        }
        return code;
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank() || name.length() > 200) {
            throw new InvalidRequestException("name", "name must be 1-200 characters");
        }
        return name.trim();
    }

    public UUID getParentId() {
        return parentId;
    }

    public NodeType getParentType() {
        return parentType;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getPath() {
        return path;
    }

    public NodeStatus getStatus() {
        return status;
    }
}
