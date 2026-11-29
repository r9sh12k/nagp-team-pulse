package com.teampulse.events;

import java.util.List;
import java.util.UUID;

/** Events published by {@code identity-service} (source {@value EventTypes#SOURCE_IDENTITY}). */
public final class IdentityEvents {

    private IdentityEvents() {
    }

    /** A BU, Account or Project was created under its parent. */
    public record OrgNodeCreated(UUID nodeId, String nodeType, UUID parentId, String code, String name, String path)
            implements DomainEvent {
        @Override public String eventName() { return EventTypes.ORG_NODE_CREATED; }
        @Override public UUID aggregateId() { return nodeId; }
    }

    /** A node was renamed or its status changed. */
    public record OrgNodeUpdated(UUID nodeId, String nodeType, String name, String path, String status)
            implements DomainEvent {
        @Override public String eventName() { return EventTypes.ORG_NODE_UPDATED; }
        @Override public UUID aggregateId() { return nodeId; }
    }

    /**
     * A node (and therefore its whole subtree) moved. Consumers rewrite every stored path that starts
     * with {@code oldPath} on a segment boundary.
     */
    public record OrgNodeMoved(UUID nodeId, String nodeType, String oldPath, String newPath) implements DomainEvent {
        @Override public String eventName() { return EventTypes.ORG_NODE_MOVED; }
        @Override public UUID aggregateId() { return nodeId; }
    }

    /** A node was archived (optionally with its subtree). */
    public record OrgNodeArchived(UUID nodeId, String nodeType, String path) implements DomainEvent {
        @Override public String eventName() { return EventTypes.ORG_NODE_ARCHIVED; }
        @Override public UUID aggregateId() { return nodeId; }
    }

    /** Recipient-facing employee profile carried by onboarding/update events. */
    public record EmployeeProfile(UUID employeeId, String employeeNo, String email, String displayName,
                                  String timezone, String homePath) {
    }

    public record EmployeeOnboarded(EmployeeProfile employee) implements DomainEvent {
        @Override public String eventName() { return EventTypes.EMPLOYEE_ONBOARDED; }
        @Override public UUID aggregateId() { return employee.employeeId(); }
    }

    public record EmployeeUpdated(EmployeeProfile employee) implements DomainEvent {
        @Override public String eventName() { return EventTypes.EMPLOYEE_UPDATED; }
        @Override public UUID aggregateId() { return employee.employeeId(); }
    }

    /** The employee's home node (active primary membership) changed. */
    public record EmployeeMoved(UUID employeeId, String oldHomePath, String newHomePath) implements DomainEvent {
        @Override public String eventName() { return EventTypes.EMPLOYEE_MOVED; }
        @Override public UUID aggregateId() { return employeeId; }
    }

    /** Starts the erasure saga: every service deletes or anonymises the employee's personal data (ADR-030). */
    public record EmployeeOffboarded(UUID employeeId) implements DomainEvent {
        @Override public String eventName() { return EventTypes.EMPLOYEE_OFFBOARDED; }
        @Override public UUID aggregateId() { return employeeId; }
    }

    /** Audit-only notification; tokens carry grants, so no consumer needs it for authorization. */
    public record RoleGrantsChanged(UUID employeeId, List<String> grants) implements DomainEvent {
        @Override public String eventName() { return EventTypes.ROLE_GRANTS_CHANGED; }
        @Override public UUID aggregateId() { return employeeId; }
    }

    /** Emitted by every service once it has erased an offboarded employee's personal data. */
    public record ErasureCompleted(UUID employeeId, String service) implements DomainEvent {
        @Override public String eventName() { return EventTypes.ERASURE_COMPLETED; }
        @Override public UUID aggregateId() { return employeeId; }
    }
}
