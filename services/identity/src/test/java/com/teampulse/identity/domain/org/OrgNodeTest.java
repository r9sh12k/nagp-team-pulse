package com.teampulse.identity.domain.org;

import com.teampulse.events.UuidV7;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Hierarchy invariants I1-I3 at the domain level (the database enforces them again). */
class OrgNodeTest {

    private final UUID orgId = UuidV7.next();
    private final OrgNode org = OrgNode.organization(orgId, "ACME", "Acme Group");
    private final BusinessUnit bu = new BusinessUnit(org, "DIGI", "Digital Engineering", "CC-1");
    private final Account account = new Account(bu, "CONTOSO", "Contoso", "Contoso Ltd");
    private final Project project = new Project(account, "TP", "TeamPulse", null, null);

    @Test
    void pathIsParentPathPlusOwnId() {
        assertThat(org.getPath()).isEqualTo("/" + orgId);
        assertThat(project.getPath())
                .isEqualTo("/" + orgId + "/" + bu.getId() + "/" + account.getId() + "/" + project.getId());
    }

    @Test
    void rejectsAParentThatIsNotExactlyOneLevelUp() {
        assertThatThrownBy(() -> new Project(bu, "BAD", "Project under BU", null, null))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("ACCOUNT");
    }

    @Test
    void movesUnderANewParentOfTheRightLevel() {
        BusinessUnit otherBu = new BusinessUnit(org, "OPS", "Operations", null);

        String oldPath = account.moveUnder(otherBu);

        assertThat(oldPath).isEqualTo("/" + orgId + "/" + bu.getId() + "/" + account.getId());
        assertThat(account.getPath()).isEqualTo("/" + orgId + "/" + otherBu.getId() + "/" + account.getId());
        assertThat(account.getParentId()).isEqualTo(otherBu.getId());
    }

    @Test
    void cannotMoveToTheWrongLevelOrIntoItsOwnSubtree() {
        assertThatThrownBy(() -> account.moveUnder(org)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> org.moveUnder(bu)).isInstanceOf(ConflictException.class);
    }

    @Test
    void archivedNodesRejectChanges() {
        project.archive();

        assertThat(project.isActive()).isFalse();
        assertThatThrownBy(() -> project.rename("New")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(project::archive).isInstanceOf(ConflictException.class);
    }

    @Test
    void validatesCodesAndProjectDates() {
        assertThatThrownBy(() -> new BusinessUnit(org, "has space", "x", null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> new Project(account, "P2", "x", java.time.LocalDate.of(2026, 2, 1),
                java.time.LocalDate.of(2026, 1, 1))).isInstanceOf(InvalidRequestException.class);
    }
}
