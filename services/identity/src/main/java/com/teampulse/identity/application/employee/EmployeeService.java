package com.teampulse.identity.application.employee;

import com.teampulse.identity.application.auth.CredentialService;
import com.teampulse.events.IdentityEvents.EmployeeMoved;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.EmployeeOnboarded;
import com.teampulse.events.IdentityEvents.EmployeeProfile;
import com.teampulse.events.IdentityEvents.EmployeeUpdated;
import com.teampulse.identity.application.audit.AuditTrail;
import com.teampulse.identity.application.erasure.ErasureTracker;
import com.teampulse.identity.domain.employee.Employee;
import com.teampulse.identity.domain.employee.EmployeeStatus;
import com.teampulse.identity.domain.employee.NodeMembership;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.identity.infrastructure.persistence.EmployeeRepository;
import com.teampulse.identity.infrastructure.persistence.NodeMembershipRepository;
import com.teampulse.identity.infrastructure.persistence.OrgNodeRepository;
import com.teampulse.identity.infrastructure.persistence.RoleAssignmentRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.filter.TextQuery;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Employee provisioning, home-node changes and offboarding (P1.2). Authorization (ORG_MANAGE) is
 * enforced at the API layer; this service enforces the domain invariants I5/I6.
 */
@Service
@Transactional
public class EmployeeService {

    private final EmployeeRepository employees;
    private final NodeMembershipRepository memberships;
    private final OrgNodeRepository nodes;
    private final RoleAssignmentRepository grants;
    private final HomeNodeResolver homes;
    private final OutboxWriter outbox;
    private final AuditTrail audit;
    private final ErasureTracker erasure;
    private final Clock clock;

    private final CredentialService credentials;

    public EmployeeService(EmployeeRepository employees, NodeMembershipRepository memberships, OrgNodeRepository nodes,
                           RoleAssignmentRepository grants, HomeNodeResolver homes, OutboxWriter outbox,
                           AuditTrail audit, ErasureTracker erasure, CredentialService credentials, Clock clock) {
        this.credentials = credentials;
        this.employees = employees;
        this.memberships = memberships;
        this.nodes = nodes;
        this.grants = grants;
        this.homes = homes;
        this.outbox = outbox;
        this.audit = audit;
        this.erasure = erasure;
        this.clock = clock;
    }

    public EmployeeView create(EmployeeCommands.CreateEmployee cmd) {
        employees.findByEmployeeNo(cmd.employeeNo()).ifPresent(existing -> {
            throw new ConflictException("Employee number " + cmd.employeeNo() + " already exists");
        });
        Employee employee = employees.save(new Employee(cmd.employeeNo(), cmd.email(), cmd.displayName(), cmd.timezone()));

        String homePath = null;
        if (cmd.homeNodeId() != null) {
            OrgNode home = requireActiveNode(cmd.homeNodeId());
            memberships.save(NodeMembership.primary(employee.getId(), home.getId(), cmd.projectRole(), today()));
            homePath = home.getPath();
        }
        outbox.append(new EmployeeOnboarded(profile(employee, homePath)));
        audit.record("EMPLOYEE_CREATED", "EMPLOYEE", employee.getId(), Map.of("employeeNo", employee.getEmployeeNo()));
        return EmployeeView.of(employee, cmd.homeNodeId(), homePath);
    }

    public EmployeeView update(UUID employeeId, long expectedVersion, EmployeeCommands.UpdateEmployee cmd) {
        Employee employee = require(employeeId);
        ETags.verify(expectedVersion, employee.getVersion());
        employee.updateProfile(
                Objects.requireNonNullElse(cmd.email(), employee.getEmail()),
                Objects.requireNonNullElse(cmd.displayName(), employee.getDisplayName()),
                Objects.requireNonNullElse(cmd.timezone(), employee.getTimezone()));
        employees.flush();

        String homePath = homes.homePathOf(employeeId);
        outbox.append(new EmployeeUpdated(profile(employee, homePath)));
        audit.record("EMPLOYEE_UPDATED", "EMPLOYEE", employeeId, Map.of());
        return view(employee);
    }

    /**
     * Moves the employee to a new home node: the current primary membership is closed and a new one opened
     * (invariant I6). The old row is flushed first so the partial unique index (I5) never sees two
     * active primaries.
     */
    public EmployeeView changeHome(UUID employeeId, EmployeeCommands.ChangeHome cmd) {
        Employee employee = require(employeeId);
        if (!employee.isActive()) {
            throw new ConflictException("A leaver cannot be moved");
        }
        OrgNode newHome = requireActiveNode(cmd.nodeId());
        LocalDate effectiveFrom = cmd.effectiveFrom() != null ? cmd.effectiveFrom() : today();
        String oldPath = homes.homePathOf(employeeId);

        memberships.findActivePrimary(employeeId).ifPresent(current -> {
            if (current.getNodeId().equals(newHome.getId())) {
                throw new ConflictException("Employee is already homed at node " + newHome.getId());
            }
            current.close(effectiveFrom.minusDays(1));
            memberships.saveAndFlush(current);
        });
        memberships.save(NodeMembership.primary(employeeId, newHome.getId(), cmd.projectRole(), effectiveFrom));

        outbox.append(new EmployeeMoved(employeeId, oldPath, newHome.getPath()));
        audit.record("EMPLOYEE_MOVED", "EMPLOYEE", employeeId, Map.of("nodeId", newHome.getId()));
        return EmployeeView.of(employee, newHome.getId(), newHome.getPath());
    }

    /**
     * Offboards a leaver: status LEAVER, all grants revoked, home membership closed, and the erasure saga
     * started with {@code EmployeeOffboarded} (ADR-030).
     */
    public EmployeeView offboard(UUID employeeId) {
        Employee employee = require(employeeId);
        employee.offboard();
        grants.findByEmployeeIdAndRevokedAtIsNull(employeeId).forEach(g -> g.revoke(clock.instant()));
        memberships.findActivePrimary(employeeId).ifPresent(m -> m.close(today()));
        credentials.delete(employeeId);

        outbox.append(new EmployeeOffboarded(employeeId));
        erasure.start(employeeId, employee.getOrgId());
        audit.record("EMPLOYEE_OFFBOARDED", "EMPLOYEE", employeeId, Map.of());
        return EmployeeView.of(employee, null, null);
    }

    @Transactional(readOnly = true)
    public EmployeeView get(UUID employeeId) {
        return view(require(employeeId));
    }

    /** Lists employees, newest first, optionally filtered by status and free text (name or email). */
    @Transactional(readOnly = true)
    public CursorPage<EmployeeView> list(String q, EmployeeStatus status, PageQuery page) {
        Specification<Employee> filter = (root, query, cb) -> cb.conjunction();
        String text = TextQuery.normalize(q);
        if (text != null) {
            String pattern = TextQuery.likePattern(text);
            filter = filter.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("displayName")), pattern, '\\'),
                    cb.like(root.get("email"), pattern, '\\')));
        }
        if (status != null) {
            filter = filter.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        return KeysetPaging.page(employees, filter, page, this::view);
    }

    private EmployeeView view(Employee employee) {
        return homes.homeOf(employee.getId())
                .map(home -> EmployeeView.of(employee, home.nodeId(), home.path()))
                .orElseGet(() -> EmployeeView.of(employee, null, null));
    }

    private Employee require(UUID employeeId) {
        return employees.findById(employeeId).orElseThrow(() -> ResourceNotFoundException.of("Employee", employeeId));
    }

    private OrgNode requireActiveNode(UUID nodeId) {
        OrgNode node = nodes.findById(nodeId).orElseThrow(() -> ResourceNotFoundException.of("Node", nodeId));
        if (!node.isActive()) {
            throw new InvalidRequestException("nodeId", "Node " + nodeId + " is archived");
        }
        return node;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }

    static EmployeeProfile profile(Employee e, String homePath) {
        return new EmployeeProfile(e.getId(), e.getEmployeeNo(), e.getEmail(), e.getDisplayName(), e.getTimezone(),
                homePath);
    }
}
