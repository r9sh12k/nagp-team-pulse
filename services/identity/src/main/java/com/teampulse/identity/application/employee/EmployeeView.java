package com.teampulse.identity.application.employee;

import com.teampulse.identity.domain.employee.Employee;

import java.util.UUID;

/**
 * Administrative view of an employee (ORG_ADMIN only). Contains HR profile data, never wellness data.
 *
 * @param homeNodeId node of the active primary membership, or {@code null}
 */
public record EmployeeView(UUID id, String employeeNo, String email, String displayName, String timezone,
                           String status, UUID homeNodeId, String homePath, long version) {

    static EmployeeView of(Employee e, UUID homeNodeId, String homePath) {
        return new EmployeeView(e.getId(), e.getEmployeeNo(), e.getEmail(), e.getDisplayName(), e.getTimezone(),
                e.getStatus().name(), homeNodeId, homePath, e.getVersion());
    }
}
