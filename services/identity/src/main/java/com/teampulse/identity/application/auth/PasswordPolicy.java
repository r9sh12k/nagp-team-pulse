package com.teampulse.identity.application.auth;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;

import java.util.Locale;

/**
 * Password rules (NIST SP 800-63B style): length over composition, plus a few cheap guards. At least 10
 * characters with a letter and a digit, at most 128, and not built from the person's own email name.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    public static void check(String password, String email) {
        String field = "newPassword";
        if (password == null || password.length() < MIN_LENGTH) {
            throw new InvalidRequestException(field, "Use at least " + MIN_LENGTH + " characters");
        }
        if (password.length() > MAX_LENGTH) {
            throw new InvalidRequestException(field, "Use at most " + MAX_LENGTH + " characters");
        }
        if (password.isBlank() || !password.chars().anyMatch(Character::isLetter)
                || !password.chars().anyMatch(Character::isDigit)) {
            throw new InvalidRequestException(field, "Include at least one letter and one digit");
        }
        if (email != null) {
            String name = email.split("@", 2)[0].toLowerCase(Locale.ROOT);
            if (name.length() >= 3 && password.toLowerCase(Locale.ROOT).contains(name)) {
                throw new InvalidRequestException(field, "Don’t use your email name in the password");
            }
        }
    }
}
