package com.teampulse.challenge.domain;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * An employee's participation in a challenge (P4.2). The team is a snapshot of the employee's home
 * node at the challenge's team level when joining (ADR-003). Appearing on the individual board is
 * opt-in, under a self-chosen alias (privacy rule P3).
 */
@Entity
@Table(name = "enrollment")
public class Enrollment extends BaseEntity {

    @Column(name = "challenge_id", nullable = false, updatable = false)
    private UUID challengeId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "team_node_id", nullable = false, updatable = false)
    private UUID teamNodeId;

    @Column(name = "team_node_path", nullable = false, updatable = false)
    private String teamNodePath;

    @Column(name = "alias", length = 40)
    private String alias;

    @Column(name = "leaderboard_opt_in", nullable = false)
    private boolean leaderboardOptIn;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private EnrollmentStatus status = EnrollmentStatus.ACTIVE;

    @Column(name = "left_at")
    private Instant leftAt;

    protected Enrollment() {
        // for JPA
    }

    public Enrollment(UUID challengeId, UUID employeeId, TeamAssignment team, String alias, boolean optIn) {
        this.challengeId = challengeId;
        this.employeeId = employeeId;
        this.teamNodeId = team.nodeId();
        this.teamNodePath = team.path();
        changeVisibility(alias, optIn);
    }

    /** Opting in to the individual board requires an alias, never the real name. */
    public final void changeVisibility(String newAlias, boolean optIn) {
        String trimmed = newAlias == null ? null : newAlias.trim();
        if (optIn && (trimmed == null || trimmed.isEmpty())) {
            throw new InvalidRequestException("alias", "An alias is required to appear on the individual leaderboard");
        }
        if (trimmed != null && trimmed.length() > 40) {
            throw new InvalidRequestException("alias", "alias must be at most 40 characters");
        }
        this.alias = trimmed;
        this.leaderboardOptIn = optIn;
    }

    public void leave(Instant now) {
        if (status == EnrollmentStatus.LEFT) {
            throw new ConflictException("Already left this challenge");
        }
        status = EnrollmentStatus.LEFT;
        leftAt = now;
    }

    /** Erasure: removes the self-chosen alias (the only personal attribute). */
    public void anonymize() {
        this.alias = null;
        this.leaderboardOptIn = false;
    }

    public boolean isActive() {
        return status == EnrollmentStatus.ACTIVE;
    }

    public UUID getChallengeId() { return challengeId; }
    public UUID getEmployeeId() { return employeeId; }
    public UUID getTeamNodeId() { return teamNodeId; }
    public String getTeamNodePath() { return teamNodePath; }
    public String getAlias() { return alias; }
    public boolean isLeaderboardOptIn() { return leaderboardOptIn; }
    public EnrollmentStatus getStatus() { return status; }
    public Instant getLeftAt() { return leftAt; }
}
