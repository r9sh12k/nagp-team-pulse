package com.teampulse.identity.application.employee;

import java.time.LocalDate;
import java.util.UUID;

/** Commands accepted by {@link EmployeeService}. */
public final class EmployeeCommands {

    private EmployeeCommands() {
    }

    /** Provision an employee, optionally with a home node. */
    public record CreateEmployee(String employeeNo, String email, String displayName, String timezone,
                                 UUID homeNodeId, String projectRole) {
    }

    /** Update the HR profile; {@code null} fields are left unchanged. */
    public record UpdateEmployee(String email, String displayName, String timezone) {
    }

    /** Change the home node; {@code effectiveFrom} defaults to today. */
    public record ChangeHome(UUID nodeId, String projectRole, LocalDate effectiveFrom) {
    }
}
