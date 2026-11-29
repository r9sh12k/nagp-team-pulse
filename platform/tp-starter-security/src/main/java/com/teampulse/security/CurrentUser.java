package com.teampulse.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * Static access to the employee behind the current request. Personal-data endpoints use
 * {@link #require()} so the data subject always comes from the token, never from a parameter
 * (privacy rule P1).
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    /** The current employee, if the request carries a user token. */
    public static Optional<TeamPulsePrincipal> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof TeamPulseAuthentication tp) {
            return Optional.of(tp.teamPulsePrincipal());
        }
        return Optional.empty();
    }

    /**
     * The current employee.
     *
     * @throws AccessDeniedException if the caller is not an employee (e.g. a service client)
     */
    public static TeamPulsePrincipal require() {
        return find().orElseThrow(() -> new AccessDeniedException("An employee access token is required"));
    }
}
