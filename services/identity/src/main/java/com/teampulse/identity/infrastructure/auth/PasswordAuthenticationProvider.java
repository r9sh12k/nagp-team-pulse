package com.teampulse.identity.infrastructure.auth;

import com.teampulse.identity.application.auth.CredentialService;
import com.teampulse.identity.application.auth.CredentialService.LoginResult;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

import java.time.Clock;
import java.util.List;

/**
 * Email + password sign-in for the login page. The authenticated principal is named by the employee id, which
 * the token customizer uses as the token subject to resolve the employee's claims.
 *
 * <p>The authentication carries a {@code FACTOR_PASSWORD} authority with its time: the Authorization Server
 * derives the ID token's {@code auth_time} from it (without one, token issuance fails).
 */
public class PasswordAuthenticationProvider implements AuthenticationProvider {

    static final String INVALID = "Email or password is incorrect";

    private final CredentialService credentials;
    private final Clock clock;

    public PasswordAuthenticationProvider(CredentialService credentials, Clock clock) {
        this.credentials = credentials;
        this.clock = clock;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        String email = authentication.getName();
        String password = authentication.getCredentials() == null ? null : authentication.getCredentials().toString();
        LoginResult result = credentials.authenticate(email, password);
        return switch (result) {
            case LoginResult.Success ok -> {
                List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_EMPLOYEE"),
                        FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.PASSWORD_AUTHORITY)
                                .issuedAt(clock.instant()).build());
                User principal = new User(ok.employeeId().toString(), "", authorities);
                yield UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
            }
            case LoginResult.Locked locked -> throw new LockedException("Account locked until " + locked.until());
            case LoginResult.Rejected rejected -> throw new BadCredentialsException(INVALID);
        };
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
