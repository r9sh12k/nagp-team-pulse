package com.teampulse.habit.domain;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A goal shared by a team — any hierarchy node (ADR-003). Employees homed under the node may opt in;
 * progress is only ever shown in aggregate with k-anonymity (rule P2).
 */
@Entity
@Table(name = "team_goal")
public class TeamGoal extends BaseEntity {

    @Column(name = "node_id", nullable = false, updatable = false)
    private UUID nodeId;

    /** Current path of the node; kept in sync with {@code OrgNodeMoved}. */
    @Column(name = "node_path", nullable = false)
    private String nodePath;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "activity_type", nullable = false, length = 40, updatable = false)
    private String activityType;

    @Column(name = "unit", nullable = false, length = 20, updatable = false)
    private String unit;

    @Column(name = "target_value", nullable = false)
    private BigDecimal targetValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "period", nullable = false, length = 10)
    private HabitPeriod period;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private TeamGoalStatus status = TeamGoalStatus.ACTIVE;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected TeamGoal() {
        // for JPA
    }

    /**
     * @throws InvalidRequestException if the activity type is sensitive (rule P4) or inactive, or the dates
     *                                 are inconsistent
     */
    public TeamGoal(UUID nodeId, String nodePath, String name, ActivityType type, BigDecimal targetValue,
                    HabitPeriod period, LocalDate startDate, LocalDate endDate, UUID createdBy) {
        if (type.isSensitive()) {
            throw new InvalidRequestException("activityType", "Team goals cannot use a sensitive activity type");
        }
        if (!type.isActive()) {
            throw new InvalidRequestException("activityType", "Activity type " + type.getCode() + " is not available");
        }
        if (startDate == null) {
            throw new InvalidRequestException("startDate", "startDate is required");
        }
        this.nodeId = nodeId;
        this.nodePath = nodePath;
        this.activityType = type.getCode();
        this.unit = type.getUnit();
        this.startDate = startDate;
        this.createdBy = createdBy;
        update(name, targetValue, period, endDate);
    }

    public final void update(String newName, BigDecimal newTarget, HabitPeriod newPeriod, LocalDate newEndDate) {
        requireActive();
        if (newName == null || newName.isBlank() || newName.length() > 100) {
            throw new InvalidRequestException("name", "name must be 1-100 characters");
        }
        if (newTarget == null || newTarget.signum() <= 0) {
            throw new InvalidRequestException("targetValue", "targetValue must be positive");
        }
        if (newEndDate != null && newEndDate.isBefore(startDate)) {
            throw new InvalidRequestException("endDate", "endDate must not be before startDate");
        }
        this.name = newName.trim();
        this.targetValue = newTarget;
        this.period = newPeriod == null ? HabitPeriod.DAILY : newPeriod;
        this.endDate = newEndDate;
    }

    public void archive() {
        requireActive();
        status = TeamGoalStatus.ARCHIVED;
    }

    public boolean isActive() {
        return status == TeamGoalStatus.ACTIVE;
    }

    private void requireActive() {
        if (!isActive()) {
            throw new ConflictException("Team goal " + getId() + " is archived");
        }
    }

    public UUID getNodeId() {
        return nodeId;
    }

    public String getNodePath() {
        return nodePath;
    }

    public String getName() {
        return name;
    }

    public String getActivityType() {
        return activityType;
    }

    public String getUnit() {
        return unit;
    }

    public BigDecimal getTargetValue() {
        return targetValue;
    }

    public HabitPeriod getPeriod() {
        return period;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public TeamGoalStatus getStatus() {
        return status;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
