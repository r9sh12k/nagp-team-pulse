package com.teampulse.identity.application.auth;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyTest {

    @Test
    void acceptsALongEnoughPasswordWithALetterAndADigit() {
        assertThatCode(() -> PasswordPolicy.check("TeamPulse@2026", "ada@acme.example")).doesNotThrowAnyException();
        assertThatCode(() -> PasswordPolicy.check("correct horse battery 9", "ada@acme.example")).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"short1A", "onlyletterspassword", "1234567890123", "          "})
    void rejectsWeakPasswords(String password) {
        assertThatThrownBy(() -> PasswordPolicy.check(password, "ada@acme.example"))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void rejectsTheEmailNameAndOverlongPasswords() {
        assertThatThrownBy(() -> PasswordPolicy.check("Lovelace2026!", "lovelace@acme.example"))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check("a1".repeat(65), "ada@acme.example"))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> PasswordPolicy.check(null, null)).isInstanceOf(InvalidRequestException.class);
    }
}
