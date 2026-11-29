package com.teampulse.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Collection;

/**
 * Authentication for an employee's (user-context) access token. Extends {@link JwtAuthenticationToken}
 * so the raw token stays available for relaying, and exposes the parsed {@link TeamPulsePrincipal}.
 */
public class TeamPulseAuthentication extends JwtAuthenticationToken {

    private final TeamPulsePrincipal teamPulsePrincipal;

    public TeamPulseAuthentication(Jwt jwt, TeamPulsePrincipal principal,
                                   Collection<? extends GrantedAuthority> authorities) {
        super(jwt, authorities, principal.employeeId().toString());
        this.teamPulsePrincipal = principal;
    }

    public TeamPulsePrincipal teamPulsePrincipal() {
        return teamPulsePrincipal;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof TeamPulseAuthentication other && super.equals(other)
                && teamPulsePrincipal.equals(other.teamPulsePrincipal);
    }

    @Override
    public int hashCode() {
        return 31 * super.hashCode() + teamPulsePrincipal.hashCode();
    }
}
