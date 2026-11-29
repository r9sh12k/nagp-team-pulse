package com.teampulse.identity.application.access;

import com.teampulse.events.IdentityEvents.RoleGrantsChanged;
import com.teampulse.identity.application.audit.AuditTrail;
import com.teampulse.identity.application.auth.TokenClaimsService;
import com.teampulse.identity.domain.access.GrantSource;
import com.teampulse.identity.domain.access.RoleAssignment;
import com.teampulse.identity.domain.employee.Employee;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.identity.infrastructure.persistence.EmployeeRepository;
import com.teampulse.identity.infrastructure.persistence.OrgNodeRepository;
import com.teampulse.identity.infrastructure.persistence.RoleAssignmentRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.security.AuthorizationEvaluator;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.Permission;
import com.teampulse.security.Role;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Grant and revoke scoped access roles (P1.3). Changes reach every service within the 10-minute
 * access-token lifetime, because tokens carry the grants (ADR-004).
 */
@Service
@Transactional
public class RoleAssignmentService {

    private final RoleAssignmentRepository assignments;
    private final EmployeeRepository employees;
    private final OrgNodeRepository nodes;
    private final AuthorizationEvaluator authz;
    private final TokenClaimsService claims;
    private final OutboxWriter outbox;
    private final AuditTrail audit;
    private final Clock clock;

    public RoleAssignmentService(RoleAssignmentRepository assignments, EmployeeRepository employees,
                                 OrgNodeRepository nodes, AuthorizationEvaluator authz, TokenClaimsService claims,
                                 OutboxWriter outbox, AuditTrail audit, Clock clock) {
        this.assignments = assignments;
        this.employees = employees;
        this.nodes = nodes;
        this.authz = authz;
        this.claims = claims;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    /** Grants {@code role} at {@code scopeNodeId}; the caller needs ORG_MANAGE on that node. */
    public RoleAssignmentView grant(UUID employeeId, Role role, UUID scopeNodeId, Instant expiresAt) {
        authz.requireOrForbidden(Permission.ORG_MANAGE, scopeNodeId);
        Employee employee = employees.findById(employeeId)
                .orElseThrow(() -> ResourceNotFoundException.of("Employee", employeeId));
        if (!employee.isActive()) {
            throw new ConflictException("Grants cannot be given to a leaver");
        }
        OrgNode scope = nodes.findById(scopeNodeId).orElseThrow(() -> ResourceNotFoundException.of("Node", scopeNodeId));

        RoleAssignment assignment = RoleAssignment.grant(employeeId, role, scopeNodeId, scope.nodeType(),
                GrantSource.MANUAL, CurrentUser.require().employeeId(), expiresAt, clock.instant());
        assignments.saveAndFlush(assignment);

        publishChange(employeeId);
        audit.record("ROLE_GRANTED", "ROLE_ASSIGNMENT", assignment.getId(),
                Map.of("employeeId", employeeId, "role", role, "scopeNodeId", scopeNodeId));
        return RoleAssignmentView.of(assignment, scope.getPath());
    }

    public RoleAssignmentView revoke(UUID assignmentId) {
        RoleAssignment assignment = assignments.findById(assignmentId)
                .orElseThrow(() -> ResourceNotFoundException.of("RoleAssignment", assignmentId));
        authz.requireOrForbidden(Permission.ORG_MANAGE, assignment.getScopeNodeId());
        assignment.revokeBy(CurrentUser.require().employeeId(), clock.instant());
        assignments.flush();

        publishChange(assignment.getEmployeeId());
        audit.record("ROLE_REVOKED", "ROLE_ASSIGNMENT", assignmentId, Map.of("employeeId", assignment.getEmployeeId()));
        return RoleAssignmentView.of(assignment, scopePath(assignment));
    }

    /** Lists assignments, optionally for one employee; revoked ones only when asked for. */
    @Transactional(readOnly = true)
    public CursorPage<RoleAssignmentView> list(UUID employeeId, boolean includeRevoked, PageQuery page) {
        Specification<RoleAssignment> filter = (root, query, cb) -> cb.conjunction();
        if (employeeId != null) {
            filter = filter.and((root, query, cb) -> cb.equal(root.get("employeeId"), employeeId));
        }
        if (!includeRevoked) {
            filter = filter.and((root, query, cb) -> cb.isNull(root.get("revokedAt")));
        }
        return KeysetPaging.page(assignments, filter, page, a -> RoleAssignmentView.of(a, scopePath(a)));
    }

    private void publishChange(UUID employeeId) {
        outbox.append(new RoleGrantsChanged(employeeId, claims.effectiveGrants(employeeId)));
    }

    private String scopePath(RoleAssignment assignment) {
        return nodes.findById(assignment.getScopeNodeId()).map(OrgNode::getPath).orElse(null);
    }

    /** API view of a role assignment. */
    public record RoleAssignmentView(UUID id, UUID employeeId, Role role, UUID scopeNodeId, String scopePath,
                                     GrantSource source, UUID grantedBy, Instant expiresAt, Instant revokedAt) {
        static RoleAssignmentView of(RoleAssignment a, String scopePath) {
            return new RoleAssignmentView(a.getId(), a.getEmployeeId(), a.getRole(), a.getScopeNodeId(), scopePath,
                    a.getSource(), a.getGrantedBy(), a.getExpiresAt(), a.getRevokedAt());
        }
    }
}
