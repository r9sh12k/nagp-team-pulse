package com.teampulse.identity.application.auth;

import java.util.List;
import java.util.UUID;

/**
 * Everything identity knows about an employee that goes into an access token (Backend.md §4.4) and
 * into {@code GET /api/v1/me} (role-based navigation in the SPA).
 *
 * @param grants effective grants in token form {@code ROLE:/path}
 */
public record EmployeeClaims(UUID employeeId, UUID orgId, String displayName, String email, String homePath,
                             List<String> grants, String timezone, boolean active) {
}
