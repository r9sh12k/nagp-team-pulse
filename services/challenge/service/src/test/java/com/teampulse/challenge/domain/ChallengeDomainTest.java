package com.teampulse.challenge.domain;

import com.teampulse.challenge.domain.Challenge.ChallengeDefinition;
import com.teampulse.challenge.domain.TeamLeaderboard.TeamStanding;
import com.teampulse.challenge.domain.TeamLeaderboard.TeamTotals;
import com.teampulse.security.NodeType;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** P4.1 state transitions, P4.2 team resolution, P4.4 ranking and k-minimum (ADR-020). */
class ChallengeDomainTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 1);

    @ParameterizedTest(name = "{0} -> {1}: {2}")
    @CsvSource({
            "DRAFT, PUBLISHED, true", "DRAFT, ACTIVE, false", "DRAFT, CANCELLED, true",
            "PUBLISHED, ACTIVE, true", "PUBLISHED, COMPLETED, false",
            "ACTIVE, COMPLETED, true", "ACTIVE, DRAFT, false",
            "COMPLETED, CANCELLED, false", "CANCELLED, PUBLISHED, false"
    })
    void stateTransitionTable(ChallengeStatus from, ChallengeStatus to, boolean allowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
    }

    @Test
    void lifecycleFromDraftToCompleted() {
        Challenge challenge = challenge(NodeType.PROJECT);

        challenge.publish(START.minusDays(3));
        assertThat(challenge.activateIfStarted(START.minusDays(1))).isFalse();
        assertThat(challenge.activateIfStarted(START)).isTrue();
        challenge.complete();

        assertThat(challenge.getStatus()).isEqualTo(ChallengeStatus.COMPLETED);
        assertThatThrownBy(challenge::cancel).isInstanceOf(ConflictException.class);
    }

    @Test
    void onlyDraftsCanBeEdited() {
        Challenge challenge = challenge(NodeType.PROJECT);
        challenge.publish(START);

        assertThatThrownBy(() -> challenge.edit(definition(NodeType.PROJECT, null), NodeType.BU))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void windowMayNotStartInThePastNorRunLongerThanAYear() {
        ChallengeDefinition ok = definition(NodeType.PROJECT, null);
        Challenge.requireValidWindow(ok, START);
        Challenge.requireValidWindow(ok, START.plusDays(1)); // west of UTC it is still the start day
        assertThatThrownBy(() -> Challenge.requireValidWindow(ok, START.plusDays(2)))
                .as("started two days ago").isInstanceOf(InvalidRequestException.class);

        ChallengeDefinition year = new ChallengeDefinition("Long", null, NodeType.PROJECT, Set.of("STEPS"),
                ScoringMetric.SUM_QUANTITY, null, null, START, START.plusDays(Challenge.MAX_DAYS - 1), null);
        Challenge.requireValidWindow(year, START);
        ChallengeDefinition tooLong = new ChallengeDefinition("Too long", null, NodeType.PROJECT, Set.of("STEPS"),
                ScoringMetric.SUM_QUANTITY, null, null, START, START.plusDays(Challenge.MAX_DAYS), null);
        assertThatThrownBy(() -> Challenge.requireValidWindow(tooLong, START)).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void validatesTeamLevelAndK() {
        assertThatThrownBy(() -> new Challenge(UUID.randomUUID(), "/o/b/a", NodeType.ACCOUNT, UUID.randomUUID(),
                definition(NodeType.BU, null))).as("team level above scope").isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> new Challenge(UUID.randomUUID(), "/o/b", NodeType.BU, UUID.randomUUID(),
                definition(NodeType.PROJECT, 4))).as("k below 5").isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void resolvesTheTeamAtTheChallengeLevel() {
        UUID org = UUID.randomUUID(), bu = UUID.randomUUID(), acc = UUID.randomUUID(), prj = UUID.randomUUID();
        String home = "/" + org + "/" + bu + "/" + acc + "/" + prj;

        assertThat(TeamAssignment.resolve(home, NodeType.ACCOUNT))
                .contains(new TeamAssignment(acc, "/" + org + "/" + bu + "/" + acc));
        assertThat(TeamAssignment.resolve("/" + org + "/" + bu, NodeType.PROJECT))
                .as("bench staff homed at a BU has no project team").isEmpty();
    }

    @Test
    void ranksPerCapitaAndNeverScoresTeamsBelowK() {
        UUID big = UUID.randomUUID(), small = UUID.randomUUID(), tiny = UUID.randomUUID();
        List<TeamStanding> board = TeamLeaderboard.rank(List.of(
                totals(big, "50000", 10, 8),     // 5000 per capita
                totals(small, "36000", 6, 6),    // 6000 per capita -> wins despite fewer points
                totals(tiny, "99999", 4, 4)), 5); // 4 members < k

        assertThat(board).extracting(TeamStanding::teamNodeId).containsExactly(small, big, tiny);
        assertThat(board.get(0).rank()).isEqualTo(1);
        assertThat(board.get(0).score()).isEqualByComparingTo("6000");
        assertThat(board.get(2).enoughParticipants()).isFalse();
        assertThat(board.get(2).score()).as("nothing derived from a small group is disclosed").isNull();
    }

    @Test
    void breaksTiesOnParticipationThenOnWhoReachedTheScoreFirst() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        Instant early = Instant.parse("2026-12-02T08:00:00Z");
        Instant late = Instant.parse("2026-12-02T09:00:00Z");
        List<TeamStanding> board = TeamLeaderboard.rank(List.of(
                new TeamTotals(a, new BigDecimal("1000"), 5, 3, early),
                new TeamTotals(b, new BigDecimal("1000"), 5, 5, late),
                new TeamTotals(c, new BigDecimal("1000"), 5, 3, late)), 5);

        assertThat(board).extracting(TeamStanding::teamNodeId).containsExactly(b, a, c);
    }

    private static TeamTotals totals(UUID node, String points, int members, int active) {
        return new TeamTotals(node, new BigDecimal(points), members, active, null);
    }

    private static Challenge challenge(NodeType teamLevel) {
        return new Challenge(UUID.randomUUID(), "/o/b", NodeType.BU, UUID.randomUUID(), definition(teamLevel, null));
    }

    private static ChallengeDefinition definition(NodeType teamLevel, Integer k) {
        return new ChallengeDefinition("Step it up", null, teamLevel, Set.of("STEPS"), ScoringMetric.SUM_QUANTITY,
                new BigDecimal("20000"), new BigDecimal("200000"), START, START.plusDays(27), k);
    }
}
