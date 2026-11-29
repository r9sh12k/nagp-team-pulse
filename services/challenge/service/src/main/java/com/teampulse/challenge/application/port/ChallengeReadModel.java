package com.teampulse.challenge.application.port;

import com.teampulse.challenge.domain.TeamLeaderboard.TeamTotals;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port to the {@code tp-challenge} read model written by the challenge-progress and badge-evaluator
 * Lambdas of the same bounded context (ADR-014).
 */
public interface ChallengeReadModel {

    /** Team counters of a challenge (teams per challenge are in the hundreds, sorted in memory). */
    List<TeamTotals> teamTotals(UUID challengeId);

    /** Top opted-in participants from the sparse GSI (rule P3). */
    List<IndividualEntry> topIndividuals(UUID challengeId, int limit);

    Optional<BigDecimal> individualPoints(UUID challengeId, UUID employeeId);

    List<AwardedBadge> badges(UUID employeeId);

    /** One opted-in participant on the individual board: alias only, never the name. */
    record IndividualEntry(String alias, BigDecimal points) {
    }

    record AwardedBadge(String code, String name, Instant awardedAt) {
    }
}
