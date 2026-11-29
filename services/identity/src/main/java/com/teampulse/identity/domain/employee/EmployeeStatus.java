package com.teampulse.identity.domain.employee;

/** Employment status; {@code LEAVER} starts the erasure saga and blocks token issuance. */
public enum EmployeeStatus {
    ACTIVE,
    LEAVER
}
