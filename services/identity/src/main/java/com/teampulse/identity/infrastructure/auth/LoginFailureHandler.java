package com.teampulse.identity.infrastructure.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

import java.io.IOException;

/**
 * Back to the login page with a coarse reason (never which part was wrong) and the typed email kept, so the
 * person only re-enters the password.
 */
class LoginFailureHandler implements AuthenticationFailureHandler {

    private static final int MAX_EMAIL = 320;

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String email = request.getParameter("email");
        if (email != null && !email.isBlank()) {
            request.getSession().setAttribute(LoginPagesController.LAST_EMAIL,
                    email.length() > MAX_EMAIL ? email.substring(0, MAX_EMAIL) : email.trim());
        }
        String reason = exception instanceof LockedException ? "locked" : "invalid";
        response.sendRedirect(request.getContextPath() + AuthorizationServerConfig.LOGIN_PAGE + "?error=" + reason);
    }
}
