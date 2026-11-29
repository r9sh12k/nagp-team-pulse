package com.teampulse.identity.domain.access;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.security.NodeType;
import com.teampulse.security.Role;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.ForbiddenOperationException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * An access role granted to an employee at a scope node (ADR-004, invariant I7): it covers the node's
 * subtree, may expire, is never self-granted and is revoked rather than deleted (audit trail).
 */
@Entity
@Table(name = "role_assignment")
public class RoleAssignment extends BaseEntity {

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role_code", nullable = false, length = 30, updatable = false)
    private Role role;

    @Column(name = "scope_node_id", nullable = false, updatable = false)
    private UUID scopeNodeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 10, updatable = false)
    private GrantSource source;

    @Column(name = "granted_by", updatable = false)
    private UUID grantedBy;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected RoleAssignment() {
        // for JPA
    }

    /**
     * Grants {@code role} at a node of type {@code scopeType}.
     *
     * @throws InvalidRequestException     if the role cannot be granted at that level or expiry is in the past
     * @throws ForbiddenOperationException on a self-grant
     */
    public static RoleAssignment grant(UUID employeeId, Role role, UUID scopeNodeId, NodeType scopeType,
                                       GrantSource source, UUID grantedBy, Instant expiresAt, Instant now) {
        if (role == Role.EMPLOYEE) {
            throw new InvalidRequestException("role", "EMPLOYEE is implicit and cannot be granted");
        }
        if (!role.grantableAt(scopeType)) {
            throw new InvalidRequestException("scopeNodeId",
                    role + " can only be granted at " + role.allowedScopeTypes() + ", not " + scopeType);
        }
        if (grantedBy != null && grantedBy.equals(employeeId)) {
            throw new ForbiddenOperationException("Role grants can never be self-granted");
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw new InvalidRequestException("expiresAt", "expiresAt must be in the future");
        }
        RoleAssignment assignment = new RoleAssignment();
        assignment.employeeId = employeeId;
        assignment.role = role;
        assignment.scopeNodeId = scopeNodeId;
        assignment.source = source;
        assignment.grantedBy = grantedBy;
        assignment.expiresAt = expiresAt;
        return assignment;
    }

    /** A grant is effective while not revoked and not expired. */
    public boolean isEffectiveAt(Instant instant) {
        return revokedAt == null && (expiresAt == null || expiresAt.isAfter(instant));
    }

    /**
     * Revokes on behalf of {@code actor}. Like grants (I7), a person never changes their own access: otherwise
     * the last org admin could revoke themselves and leave the organization without anyone able to manage it.
     *
     * @throws ForbiddenOperationException when {@code actor} holds this grant
     */
    public void revokeBy(UUID actor, Instant now) {
        if (employeeId.equals(actor)) {
            throw new ForbiddenOperationException("You cannot revoke your own role; ask another org admin");
        }
        revoke(now);
    }

    /** System revocation (offboarding, expiry): no actor check. */
    public void revoke(Instant now) {
        if (revokedAt != null) {
            throw new ConflictException("Role assignment " + getId() + " is already revoked");
        }
        this.revokedAt = now;
    }

    public UUID getEmployeeId() {
        return employeeId;
    }

    public Role getRole() {
        return role;
    }

    public UUID getScopeNodeId() {
        return scopeNodeId;
    }

    public GrantSource getSource() {
        return source;
    }

    public UUID getGrantedBy() {
        return grantedBy;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}
