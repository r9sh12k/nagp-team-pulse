package com.teampulse.identity.api;

import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.http.HttpStatus;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.Valid;
import com.teampulse.identity.application.auth.CredentialService;
import com.teampulse.identity.application.auth.EmployeeClaims;
import com.teampulse.identity.application.auth.TokenClaimsService;
import com.teampulse.security.CurrentUser;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * {@code GET /api/v1/me}: the caller's profile, home node and effective grants. The SPA builds its
 * role-based navigation from it (P1.7). The subject always comes from the token (rule P1).
 */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final TokenClaimsService claims;
    private final CredentialService credentials;

    public MeController(TokenClaimsService claims, CredentialService credentials) {
        this.claims = claims;
        this.credentials = credentials;
    }

    @GetMapping
    public MeResponse me() {
        UUID employeeId = CurrentUser.require().employeeId();
        EmployeeClaims c = claims.claimsFor(employeeId)
                .orElseThrow(() -> ResourceNotFoundException.of("Employee", employeeId));
        return new MeResponse(c.employeeId(), c.displayName(), c.email(), c.homePath(), c.grants(), c.timezone());
    }

    /** Profile and grants of the current employee. */
    /** Self-service password change; the current password is required. */
    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        credentials.changeOwn(request.currentPassword(), request.newPassword());
    }

    public record ChangePasswordRequest(@NotBlank @Size(max = 128) String currentPassword,
                                        @NotBlank @Size(max = 128) String newPassword) {
    }

    public record MeResponse(UUID id, String displayName, String email, String homePath, List<String> grants,
                             String timezone) {
    }
}
