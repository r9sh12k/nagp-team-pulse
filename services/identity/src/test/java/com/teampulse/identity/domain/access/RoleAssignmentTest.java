package com.teampulse.identity.domain.access;

import com.teampulse.security.NodeType;
import com.teampulse.security.Role;
import com.teampulse.web.error.ApiExceptions.ForbiddenOperationException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Grant rules of invariant I7 and the scope levels of Backend.md §4.3. */
class RoleAssignmentTest {

    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");
    private final UUID employee = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();
    private final UUID node = UUID.randomUUID();

    @ParameterizedTest(name = "{0} at {1} allowed={2}")
    @CsvSource({
            "TEAM_LEAD, PROJECT, true", "TEAM_LEAD, ACCOUNT, false",
            "MANAGER, ACCOUNT, true", "MANAGER, BU, true", "MANAGER, ORG, false",
            "WELLNESS_ADMIN, BU, true", "WELLNESS_ADMIN, PROJECT, false",
            "ORG_ADMIN, ORG, true", "ORG_ADMIN, BU, false"
    })
    void respectsAllowedScopeLevels(Role role, NodeType level, boolean allowed) {
        if (allowed) {
            assertThat(grant(role, level, admin, null).getRole()).isEqualTo(role);
        } else {
            assertThatThrownBy(() -> grant(role, level, admin, null)).isInstanceOf(InvalidRequestException.class);
        }
    }

    @Test
    void neverAllowsSelfGrants() {
        assertThatThrownBy(() -> grant(Role.MANAGER, NodeType.BU, employee, null))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    void neverAllowsRevokingYourOwnGrant() {
        RoleAssignment own = grant(Role.MANAGER, NodeType.BU, admin, null);

        assertThatThrownBy(() -> own.revokeBy(employee, NOW)).isInstanceOf(ForbiddenOperationException.class);
        assertThat(own.isEffectiveAt(NOW.plusSeconds(1))).isTrue();

        own.revokeBy(admin, NOW);
        assertThat(own.isEffectiveAt(NOW.plusSeconds(1))).isFalse();
    }

    @Test
    void expiredAndRevokedGrantsAreNotEffective() {
        RoleAssignment expiring = grant(Role.MANAGER, NodeType.BU, admin, NOW.plus(Duration.ofDays(1)));
        assertThat(expiring.isEffectiveAt(NOW)).isTrue();
        assertThat(expiring.isEffectiveAt(NOW.plus(Duration.ofDays(2)))).isFalse();

        RoleAssignment revoked = grant(Role.MANAGER, NodeType.BU, admin, null);
        revoked.revoke(NOW);
        assertThat(revoked.isEffectiveAt(NOW.plusSeconds(1))).isFalse();
    }

    @Test
    void rejectsExpiryInThePastAndTheImplicitEmployeeRole() {
        assertThatThrownBy(() -> grant(Role.MANAGER, NodeType.BU, admin, NOW.minusSeconds(1)))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> grant(Role.EMPLOYEE, NodeType.ORG, admin, null))
                .isInstanceOf(InvalidRequestException.class);
    }

    private RoleAssignment grant(Role role, NodeType level, UUID grantedBy, Instant expiresAt) {
        return RoleAssignment.grant(employee, role, node, level, GrantSource.MANUAL, grantedBy, expiresAt, NOW);
    }
}
