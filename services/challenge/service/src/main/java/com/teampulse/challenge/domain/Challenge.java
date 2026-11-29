package com.teampulse.challenge.domain;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.security.NodeType;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A team competition scoped to a hierarchy node (ADR-003, ADR-020). Teams are the nodes at
 * {@code teamLevel} below the scope; scoring is per capita with a daily cap, and teams smaller than
 * {@code minTeamSize} (k) are not ranked.
 */
@Entity
@Table(name = "challenge")
public class Challenge extends BaseEntity {

    /** k-anonymity minimum (privacy rule P2, ADR-006). */
    public static final int DEFAULT_MIN_TEAM_SIZE = 5;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "description", length = 2000)
    private String description;

    @Column(name = "scope_node_id", nullable = false, updatable = false)
    private UUID scopeNodeId;

    @Column(name = "scope_path", nullable = false)
    private String scopePath;

    @Enumerated(EnumType.STRING)
    @Column(name = "team_level", nullable = false, length = 10)
    private NodeType teamLevel;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "challenge_activity_type", joinColumns = @JoinColumn(name = "challenge_id"))
    @Column(name = "activity_type", nullable = false, length = 40)
    private Set<String> activityTypes = new LinkedHashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "metric", nullable = false, length = 20)
    private ScoringMetric metric;

    @Column(name = "daily_cap")
    private BigDecimal dailyCap;

    @Column(name = "goal_value")
    private BigDecimal goalValue;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "min_team_size", nullable = false)
    private int minTeamSize = DEFAULT_MIN_TEAM_SIZE;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private ChallengeStatus status = ChallengeStatus.DRAFT;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected Challenge() {
        // for JPA
    }

    public Challenge(UUID scopeNodeId, String scopePath, NodeType scopeType, UUID createdBy, ChallengeDefinition d) {
        this.scopeNodeId = scopeNodeId;
        this.scopePath = scopePath;
        this.createdBy = createdBy;
        apply(d, scopeType);
    }

    /** Edits are allowed while the challenge is a draft. */
    public void edit(ChallengeDefinition d, NodeType scopeType) {
        if (status != ChallengeStatus.DRAFT) {
            throw new ConflictException("Only draft challenges can be edited");
        }
        apply(d, scopeType);
    }

    public void publish(LocalDate today) {
        if (endDate.isBefore(today)) {
            throw new ConflictException("A challenge that already ended cannot be published");
        }
        transitionTo(ChallengeStatus.PUBLISHED);
    }

    /** Starts a published challenge once its window opens (hourly tick). */
    public boolean activateIfStarted(LocalDate today) {
        if (status == ChallengeStatus.PUBLISHED && !today.isBefore(startDate)) {
            transitionTo(ChallengeStatus.ACTIVE);
            return true;
        }
        return false;
    }

    public void complete() {
        transitionTo(ChallengeStatus.COMPLETED);
    }

    public void cancel() {
        transitionTo(ChallengeStatus.CANCELLED);
    }

    private void transitionTo(ChallengeStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new ConflictException("Challenge cannot move from " + status + " to " + target);
        }
        status = target;
    }

    private void apply(ChallengeDefinition d, NodeType scopeType) {
        if (d.name() == null || d.name().isBlank() || d.name().length() > 120) {
            throw new InvalidRequestException("name", "name must be 1-120 characters");
        }
        if (d.activityTypes() == null || d.activityTypes().isEmpty()) {
            throw new InvalidRequestException("activityTypes", "at least one activity type is required");
        }
        if (d.startDate() == null || d.endDate() == null || d.endDate().isBefore(d.startDate())) {
            throw new InvalidRequestException("endDate", "endDate must be on or after startDate");
        }
        // Teams are BUs, Accounts or Projects at or below the scope (a Project-scoped challenge has one team).
        if (d.teamLevel() == null || d.teamLevel() == NodeType.ORG || d.teamLevel().ordinal() < scopeType.ordinal()) {
            throw new InvalidRequestException("teamLevel", "teamLevel must be BU, ACCOUNT or PROJECT and not above the "
                    + "scope level " + scopeType);
        }
        if (d.dailyCap() != null && d.dailyCap().signum() <= 0) {
            throw new InvalidRequestException("dailyCap", "dailyCap must be positive");
        }
        if (d.minTeamSize() != null && d.minTeamSize() < DEFAULT_MIN_TEAM_SIZE) {
            throw new InvalidRequestException("minTeamSize", "minTeamSize cannot be below k = " + DEFAULT_MIN_TEAM_SIZE);
        }
        this.name = d.name().trim();
        this.description = d.description();
        this.teamLevel = d.teamLevel();
        this.activityTypes = new LinkedHashSet<>(d.activityTypes());
        this.metric = d.metric() == null ? ScoringMetric.SUM_QUANTITY : d.metric();
        this.dailyCap = d.dailyCap();
        this.goalValue = d.goalValue();
        this.startDate = d.startDate();
        this.endDate = d.endDate();
        this.minTeamSize = d.minTeamSize() == null ? DEFAULT_MIN_TEAM_SIZE : d.minTeamSize();
    }

    /** Longest window a challenge may run (the API's date-range bound). */
    public static final int MAX_DAYS = 366;

    /**
     * Window rules for a new or edited draft: it may not start in the past — activity logged before anyone could
     * join would count — nor run longer than {@link #MAX_DAYS}. "Today" is the server's UTC date; one day of slack
     * keeps "starts today" valid for people west of UTC, whose today is still yesterday in UTC.
     */
    public static void requireValidWindow(ChallengeDefinition d, LocalDate todayUtc) {
        if (d.startDate() != null && d.startDate().isBefore(todayUtc.minusDays(1))) {
            throw new InvalidRequestException("startDate", "startDate cannot be in the past");
        }
        if (d.startDate() != null && d.endDate() != null
                && java.time.temporal.ChronoUnit.DAYS.between(d.startDate(), d.endDate()) >= MAX_DAYS) {
            throw new InvalidRequestException("endDate", "A challenge can run for at most " + MAX_DAYS + " days");
        }
    }

    /** Keeps the stored scope path current after the scope node moves. */
    public void rebaseScope(String newScopePath) {
        this.scopePath = newScopePath;
    }

    /** The editable definition of a challenge. */
    public record ChallengeDefinition(String name, String description, NodeType teamLevel, Set<String> activityTypes,
                                      ScoringMetric metric, BigDecimal dailyCap, BigDecimal goalValue,
                                      LocalDate startDate, LocalDate endDate, Integer minTeamSize) {
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public UUID getScopeNodeId() { return scopeNodeId; }
    public String getScopePath() { return scopePath; }
    public NodeType getTeamLevel() { return teamLevel; }
    public Set<String> getActivityTypes() { return Set.copyOf(activityTypes); }
    public ScoringMetric getMetric() { return metric; }
    public BigDecimal getDailyCap() { return dailyCap; }
    public BigDecimal getGoalValue() { return goalValue; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public int getMinTeamSize() { return minTeamSize; }
    public ChallengeStatus getStatus() { return status; }
    public UUID getCreatedBy() { return createdBy; }
}
