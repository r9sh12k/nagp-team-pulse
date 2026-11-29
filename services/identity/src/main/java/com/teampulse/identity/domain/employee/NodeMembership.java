package com.teampulse.identity.domain.employee;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Effective-dated membership of an employee in a node (invariant I6). Moving an employee closes the
 * current row and opens a new one, so history is preserved. The active primary membership defines the
 * employee's <em>home node</em> (exactly one, invariant I5, enforced by a partial unique index).
 *
 * <p>{@code projectRole} (DEVELOPER, QA, PM ...) is informational and never used for access.
 */
@Entity
@Table(name = "node_membership")
public class NodeMembership extends BaseEntity {

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "node_id", nullable = false, updatable = false)
    private UUID nodeId;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    @Column(name = "project_role", length = 40)
    private String projectRole;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    protected NodeMembership() {
        // for JPA
    }

    public static NodeMembership primary(UUID employeeId, UUID nodeId, String projectRole, LocalDate from) {
        NodeMembership membership = new NodeMembership();
        membership.employeeId = employeeId;
        membership.nodeId = nodeId;
        membership.primary = true;
        membership.projectRole = projectRole;
        membership.validFrom = from;
        return membership;
    }

    /** Ends the membership; {@code endDate} is its last effective day (inclusive, never before the start). */
    public void close(LocalDate endDate) {
        if (validTo != null) {
            throw new ConflictException("Membership " + getId() + " is already closed");
        }
        this.validTo = endDate.isBefore(validFrom) ? validFrom : endDate;
    }

    public boolean isActive() {
        return validTo == null;
    }

    public UUID getEmployeeId() {
        return employeeId;
    }

    public UUID getNodeId() {
        return nodeId;
    }

    public boolean isPrimary() {
        return primary;
    }

    public String getProjectRole() {
        return projectRole;
    }

    public LocalDate getValidFrom() {
        return validFrom;
    }

    public LocalDate getValidTo() {
        return validTo;
    }
}
