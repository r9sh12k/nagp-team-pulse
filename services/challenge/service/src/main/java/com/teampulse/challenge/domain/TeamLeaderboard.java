package com.teampulse.challenge.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Team ranking rules (ADR-020, P4.4):
 * <ul>
 *   <li>score = team points ÷ enrolled members (per capita), shown with the participation rate;</li>
 *   <li>teams with fewer than k enrolled members are listed as "not enough participants" and never
 *       ranked or scored (privacy rule P2);</li>
 *   <li>ties break on participation rate, then on who reached the score first, then on node id
 *       (fully deterministic).</li>
 * </ul>
 */
public final class TeamLeaderboard {

    private static final int SCALE = 2;

    private TeamLeaderboard() {
    }

    /** Raw team counters as stored by challenge-progress. */
    public record TeamTotals(UUID teamNodeId, BigDecimal points, int members, int activeMembers, Instant scoreReachedAt) {
    }

    /**
     * One row of the board. For unranked teams {@code rank}, {@code score} and {@code participationRate}
     * are {@code null} so nothing derived from a small group is disclosed.
     */
    public record TeamStanding(UUID teamNodeId, Integer rank, BigDecimal score, BigDecimal participationRate,
                               boolean enoughParticipants) {
    }

    public static List<TeamStanding> rank(List<TeamTotals> teams, int minTeamSize) {
        List<TeamTotals> eligible = new ArrayList<>();
        List<TeamStanding> unranked = new ArrayList<>();
        for (TeamTotals t : teams) {
            if (t.members() >= minTeamSize) {
                eligible.add(t);
            } else {
                unranked.add(new TeamStanding(t.teamNodeId(), null, null, null, false));
            }
        }
        eligible.sort(Comparator
                .comparing(TeamLeaderboard::perCapita, Comparator.reverseOrder())
                .thenComparing(TeamLeaderboard::participation, Comparator.reverseOrder())
                .thenComparing(t -> t.scoreReachedAt() == null ? Instant.MAX : t.scoreReachedAt())
                .thenComparing(TeamTotals::teamNodeId));

        List<TeamStanding> board = new ArrayList<>(teams.size());
        for (int i = 0; i < eligible.size(); i++) {
            TeamTotals t = eligible.get(i);
            board.add(new TeamStanding(t.teamNodeId(), i + 1, perCapita(t), participation(t), true));
        }
        unranked.sort(Comparator.comparing(TeamStanding::teamNodeId));
        board.addAll(unranked);
        return board;
    }

    static BigDecimal perCapita(TeamTotals t) {
        return t.members() == 0 ? BigDecimal.ZERO : t.points().divide(BigDecimal.valueOf(t.members()), SCALE, RoundingMode.HALF_UP);
    }

    static BigDecimal participation(TeamTotals t) {
        return t.members() == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(t.activeMembers()).divide(BigDecimal.valueOf(t.members()), SCALE, RoundingMode.HALF_UP);
    }
}
