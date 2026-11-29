package com.teampulse.challenge.application;

import com.teampulse.challenge.domain.Challenge;
import com.teampulse.challenge.domain.ChallengeStatus;
import com.teampulse.challenge.domain.ScoringMetric;
import com.teampulse.events.ChallengeEvents.ChallengeSnapshot;
import com.teampulse.security.NodeType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** API view of a challenge; {@code version} is the ETag. */
public record ChallengeView(UUID id, String name, String description, UUID scopeNodeId, NodeType teamLevel,
                            Set<String> activityTypes, ScoringMetric metric, BigDecimal dailyCap,
                            BigDecimal goalValue, LocalDate startDate, LocalDate endDate, int minTeamSize,
                            ChallengeStatus status, long version) {

    public static ChallengeView of(Challenge c) {
        return new ChallengeView(c.getId(), c.getName(), c.getDescription(), c.getScopeNodeId(), c.getTeamLevel(),
                c.getActivityTypes(), c.getMetric(), c.getDailyCap(), c.getGoalValue(), c.getStartDate(),
                c.getEndDate(), c.getMinTeamSize(), c.getStatus(), c.getVersion());
    }

    /** Event-carried state of a challenge (ADR-017). */
    public static ChallengeSnapshot snapshot(Challenge c) {
        return new ChallengeSnapshot(c.getId(), c.getName(), c.getScopeNodeId(), c.getScopePath(),
                c.getTeamLevel().name(), List.copyOf(c.getActivityTypes()), c.getMetric().name(), c.getDailyCap(),
                c.getGoalValue(), c.getStartDate(), c.getEndDate(), c.getMinTeamSize(), c.getStatus().name(),
                c.getVersion());
    }
}
