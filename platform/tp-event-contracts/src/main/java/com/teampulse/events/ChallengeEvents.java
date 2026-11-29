package com.teampulse.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Events published by the Challenge context: {@code challenge-service}, {@code challenge-progress}
 * and {@code badge-evaluator} (source {@value EventTypes#SOURCE_CHALLENGE}).
 */
public final class ChallengeEvents {

    private ChallengeEvents() {
    }

    /**
     * Event-carried state of a challenge.
     *
     * @param teamLevel  hierarchy level that forms the competing teams: PROJECT, ACCOUNT or BU (ADR-003)
     * @param metric     SUM_QUANTITY, ACTIVE_DAYS or COUNT_EVENTS (ADR-020)
     * @param dailyCap   per-participant daily cap on points, or {@code null} for no cap
     * @param goalValue  optional individual goal; drives 50 %/100 % progress notifications
     * @param minTeamSize teams with fewer enrolled members are not ranked (k-minimum)
     */
    public record ChallengeSnapshot(UUID challengeId, String name, UUID scopeNodeId, String scopePath,
                                    String teamLevel, List<String> activityTypes, String metric,
                                    BigDecimal dailyCap, BigDecimal goalValue, LocalDate startDate,
                                    LocalDate endDate, int minTeamSize, String status, long version) {
    }

    public record ChallengePublished(ChallengeSnapshot challenge) implements DomainEvent {
        @Override public String eventName() { return EventTypes.CHALLENGE_PUBLISHED; }
        @Override public UUID aggregateId() { return challenge.challengeId(); }
    }

    public record ChallengeUpdated(ChallengeSnapshot challenge) implements DomainEvent {
        @Override public String eventName() { return EventTypes.CHALLENGE_UPDATED; }
        @Override public UUID aggregateId() { return challenge.challengeId(); }
    }

    public record ChallengeCancelled(ChallengeSnapshot challenge) implements DomainEvent {
        @Override public String eventName() { return EventTypes.CHALLENGE_CANCELLED; }
        @Override public UUID aggregateId() { return challenge.challengeId(); }
    }

    /**
     * Final standings are persisted in {@code challenge_result} before this is emitted.
     *
     * @param podiumTeamNodeIds the (up to three) best ranked teams
     * @param podiumMemberIds   enrolled members of those teams, for the TEAM_PODIUM badge rule
     */
    public record ChallengeCompleted(ChallengeSnapshot challenge, List<UUID> podiumTeamNodeIds,
                                     List<UUID> podiumMemberIds)
            implements DomainEvent {
        @Override public String eventName() { return EventTypes.CHALLENGE_COMPLETED; }
        @Override public UUID aggregateId() { return challenge.challengeId(); }
    }

    /** An employee joined; the team node is a snapshot of their home node at join time (ADR-003). */
    public record ChallengeJoined(UUID challengeId, UUID employeeId, UUID teamNodeId, String teamNodePath,
                                  String alias, boolean leaderboardOptIn, String timezone) implements DomainEvent {
        @Override public String eventName() { return EventTypes.CHALLENGE_JOINED; }
        @Override public UUID aggregateId() { return challengeId; }
    }

    public record ChallengeLeft(UUID challengeId, UUID employeeId, UUID teamNodeId) implements DomainEvent {
        @Override public String eventName() { return EventTypes.CHALLENGE_LEFT; }
        @Override public UUID aggregateId() { return challengeId; }
    }

    /**
     * Progress after a scored activity.
     *
     * @param progressPct individual progress towards {@code goalValue} (0-100), or {@code null} without a goal
     */
    public record ChallengeProgressUpdated(UUID challengeId, UUID employeeId, BigDecimal points,
                                           Integer progressPct, UUID teamNodeId, BigDecimal teamPoints,
                                           int teamMembers) implements DomainEvent {
        @Override public String eventName() { return EventTypes.CHALLENGE_PROGRESS_UPDATED; }
        @Override public UUID aggregateId() { return challengeId; }
    }

    /**
     * One badge rule inside a published rule snapshot.
     *
     * @param ruleType     STREAK_REACHED, FIRST_ACTIVITY, TOTAL_QUANTITY, CHALLENGE_COMPLETED or TEAM_PODIUM
     * @param threshold    numeric threshold where the rule type needs one (streak length, total quantity)
     * @param activityType restricts TOTAL_QUANTITY / FIRST_ACTIVITY to one type, or {@code null} for any
     */
    public record BadgeRule(String badgeCode, String name, String ruleType, BigDecimal threshold,
                            String activityType) {
    }

    /** A versioned snapshot of all active badge rules for an organization. */
    public record BadgeRulesPublished(UUID orgId, int ruleVersion, List<BadgeRule> rules) implements DomainEvent {
        @Override public String eventName() { return EventTypes.BADGE_RULES_PUBLISHED; }
        @Override public UUID aggregateId() { return orgId; }
    }

    /** Emitted exactly once per (employee, badge) thanks to a conditional put. */
    public record BadgeAwarded(UUID employeeId, String badgeCode, String badgeName, int ruleVersion,
                               Instant awardedAt, String orgPath) implements DomainEvent {
        @Override public String eventName() { return EventTypes.BADGE_AWARDED; }
        @Override public UUID aggregateId() { return employeeId; }
    }
}
