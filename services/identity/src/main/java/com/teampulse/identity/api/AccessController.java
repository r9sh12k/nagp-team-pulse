package com.teampulse.identity.api;

import com.teampulse.identity.application.access.RoleAssignmentService;
import com.teampulse.identity.application.access.RoleAssignmentService.RoleAssignmentView;
import com.teampulse.identity.application.audit.AuditTrail;
import com.teampulse.identity.application.audit.AuditTrail.AuditEventView;
import com.teampulse.security.Role;
import com.teampulse.security.RolePermissions;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Role catalog, role grants and the audit trail (Backend.md §8.2). */
@RestController
@RequestMapping("/api/v1")
public class AccessController {

    private final RoleAssignmentService assignments;
    private final AuditTrail audit;
    private final Clock clock;

    public AccessController(RoleAssignmentService assignments, AuditTrail audit, Clock clock) {
        this.assignments = assignments;
        this.audit = audit;
        this.clock = clock;
    }

    /** The role catalog with allowed scope levels and the permissions each role grants. */
    @GetMapping("/roles")
    public List<RoleView> roles() {
        return Arrays.stream(Role.values())
                .filter(role -> role != Role.EMPLOYEE)
                .map(role -> new RoleView(role, role.allowedScopeTypes().stream().map(Enum::name).sorted().toList(),
                        RolePermissions.of(role).stream().map(Enum::name).sorted().toList()))
                .toList();
    }

    @GetMapping("/role-assignments")
    @PreAuthorize("@authz.canAnywhere(T(com.teampulse.security.Permission).ORG_MANAGE)")
    public CursorPage<RoleAssignmentView> list(@RequestParam(required = false) UUID employeeId,
                                               @RequestParam(defaultValue = "false") boolean includeRevoked,
                                               @RequestParam(required = false) Integer limit,
                                               @RequestParam(required = false) String cursor) {
        return assignments.list(employeeId, includeRevoked, PageQuery.of(limit, cursor));
    }

    @PostMapping("/role-assignments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.canAnywhere(T(com.teampulse.security.Permission).ORG_MANAGE)")
    public RoleAssignmentView grant(@Valid @RequestBody GrantRequest request) {
        return assignments.grant(request.employeeId(), request.role(), request.scopeNodeId(), request.expiresAt());
    }

    @DeleteMapping("/role-assignments/{id}")
    @PreAuthorize("@authz.canAnywhere(T(com.teampulse.security.Permission).ORG_MANAGE)")
    public RoleAssignmentView revoke(@PathVariable UUID id) {
        return assignments.revoke(id);
    }

    @GetMapping("/audit-events")
    @PreAuthorize("@authz.canAnywhere(T(com.teampulse.security.Permission).AUDIT_VIEW)")
    public CursorPage<AuditEventView> auditEvents(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID actor,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        return audit.list(AuditTrail.defaultRange(from, to, today), actor, PageQuery.of(limit, cursor));
    }

    public record RoleView(Role code, List<String> allowedScopeTypes, List<String> permissions) {
    }

    public record GrantRequest(@NotNull UUID employeeId, @NotNull Role role, @NotNull UUID scopeNodeId,
                               @Future Instant expiresAt) {
    }
}
