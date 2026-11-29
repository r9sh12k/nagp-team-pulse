package com.teampulse.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Grant parsing and segment-boundary prefix matching (Backend.md P1.5). */
class GrantTest {

    @ParameterizedTest(name = "{0} covers {1} -> {2}")
    @CsvSource({
            "/org/bu,       /org/bu,          true",
            "/org/bu,       /org/bu/acc,      true",
            "/org/bu,       /org/bu/acc/prj,  true",
            "/org/bu,       /org/bucket,      false",   // segment boundary: /a/b must not cover /a/bc
            "/org/bu,       /org,             false",   // ancestors are never covered
            "/org/bu/acc,   /org/bu/other,    false"    // siblings are never covered
    })
    void coversOnlyItsOwnSubtree(String grantPath, String target, boolean expected) {
        assertThat(new Grant(Role.MANAGER, grantPath).covers(target)).isEqualTo(expected);
    }

    @Test
    void parsesAndFormatsTokenRepresentation() {
        Grant grant = Grant.parse("TEAM_LEAD:/o/b/a/p");

        assertThat(grant.role()).isEqualTo(Role.TEAM_LEAD);
        assertThat(grant.path()).isEqualTo("/o/b/a/p");
        assertThat(grant.asClaim()).isEqualTo("TEAM_LEAD:/o/b/a/p");
    }

    @Test
    void rejectsMalformedGrants() {
        assertThatThrownBy(() -> Grant.parse("no-separator")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Grant.parse("UNKNOWN:/o")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Grant.parse("MANAGER:relative")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void orgAdminHasNoInsightAccess() {
        // Separation of duties (Backend.md §4.3).
        assertThat(new Grant(Role.ORG_ADMIN, "/o").permits(Permission.INSIGHT_VIEW_AGGREGATES)).isFalse();
        assertThat(new Grant(Role.MANAGER, "/o").permits(Permission.INSIGHT_VIEW_AGGREGATES)).isTrue();
    }

    @Test
    void principalNeedsPermissionAndCoverageFromTheSameGrant() {
        TeamPulsePrincipal principal = new TeamPulsePrincipal(
                java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "/o/b/a/p",
                java.util.List.of(new Grant(Role.ORG_ADMIN, "/o"), new Grant(Role.TEAM_LEAD, "/o/b/a/p")), null);

        // ORG_ADMIN covers /o/b2 but does not permit insights; TEAM_LEAD permits insights but does not cover it.
        assertThat(principal.hasPermissionOn(Permission.INSIGHT_VIEW_AGGREGATES, "/o/b2")).isFalse();
        assertThat(principal.hasPermissionOn(Permission.INSIGHT_VIEW_AGGREGATES, "/o/b/a/p")).isTrue();
    }
}
