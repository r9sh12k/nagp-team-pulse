package com.teampulse.identity.application.auth;

import com.teampulse.identity.application.employee.HomeNodeResolver;
import com.teampulse.identity.domain.access.RoleAssignment;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.identity.infrastructure.persistence.EmployeeRepository;
import com.teampulse.identity.infrastructure.persistence.OrgNodeRepository;
import com.teampulse.identity.infrastructure.persistence.RoleAssignmentRepository;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.security.Grant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Computes token claims straight from the system of record (ADR-005): effective grants are those not
 * revoked, not expired and scoped to an active node, rendered with the node's <em>current</em> path.
 */
@Service
public class TokenClaimsService {

    private final EmployeeRepository employees;
    private final RoleAssignmentRepository assignments;
    private final OrgNodeRepository nodes;
    private final HomeNodeResolver homes;
    private final Clock clock;
    private final TransactionTemplate readOnlyTx;

    public TokenClaimsService(EmployeeRepository employees, RoleAssignmentRepository assignments,
                              OrgNodeRepository nodes, HomeNodeResolver homes, Clock clock,
                              PlatformTransactionManager txManager) {
        this.employees = employees;
        this.assignments = assignments;
        this.nodes = nodes;
        this.homes = homes;
        this.clock = clock;
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
    }

    /** Claims of an employee in the current tenant (e.g. {@code /me}). */
    @Transactional(readOnly = true)
    public Optional<EmployeeClaims> claimsFor(UUID employeeId) {
        return employees.findById(employeeId).map(e -> new EmployeeClaims(e.getId(), e.getOrgId(), e.getDisplayName(),
                e.getEmail(), homes.homePathOf(e.getId()), effectiveGrants(e.getId()), e.getTimezone(), e.isActive()));
    }

    /**
     * Claims looked up at token issuance, where no tenant is known yet: the employee is found in the
     * system context, then the claims are computed inside the employee's own tenant.
     */
    public Optional<EmployeeClaims> claimsForTokenIssuance(UUID employeeId) {
        // Each step runs in its own read-only transaction so the Hibernate session picks up the bound tenant.
        Optional<UUID> orgId = TenantContext.callAsSystem(() -> readOnlyTx.execute(
                status -> employees.findById(employeeId).map(e -> e.getOrgId())));
        return orgId.flatMap(org -> TenantContext.callInTenant(org, () -> readOnlyTx.execute(
                status -> claimsFor(employeeId))));
    }

    /** Effective grants in token form, e.g. {@code MANAGER:/org/bu}. */
    @Transactional(readOnly = true)
    public List<String> effectiveGrants(UUID employeeId) {
        Instant now = clock.instant();
        return assignments.findByEmployeeIdAndRevokedAtIsNull(employeeId).stream()
                .filter(a -> a.isEffectiveAt(now))
                .flatMap(a -> activeScopePath(a).map(path -> new Grant(a.getRole(), path).asClaim()).stream())
                .sorted()
                .toList();
    }

    private Optional<String> activeScopePath(RoleAssignment assignment) {
        return nodes.findById(assignment.getScopeNodeId()).filter(OrgNode::isActive).map(OrgNode::getPath);
    }
}
