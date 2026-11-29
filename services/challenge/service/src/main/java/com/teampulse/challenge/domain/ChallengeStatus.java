package com.teampulse.challenge.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Challenge lifecycle DRAFT → PUBLISHED → ACTIVE → COMPLETED, with CANCELLED reachable from any
 * non-terminal state (P4.1). The allowed transitions are a table so they can be tested exhaustively.
 */
public enum ChallengeStatus {
    DRAFT,
    PUBLISHED,
    ACTIVE,
    COMPLETED,
    CANCELLED;

    private static final Map<ChallengeStatus, Set<ChallengeStatus>> TRANSITIONS = Map.of(
            DRAFT, EnumSet.of(PUBLISHED, CANCELLED),
            PUBLISHED, EnumSet.of(ACTIVE, CANCELLED),
            ACTIVE, EnumSet.of(COMPLETED, CANCELLED),
            COMPLETED, EnumSet.noneOf(ChallengeStatus.class),
            CANCELLED, EnumSet.noneOf(ChallengeStatus.class));

    public boolean canTransitionTo(ChallengeStatus target) {
        return TRANSITIONS.get(this).contains(target);
    }

    /** Employees may join published (upcoming) and active challenges (P4.2). */
    public boolean isJoinable() {
        return this == PUBLISHED || this == ACTIVE;
    }
}
