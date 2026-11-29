package com.teampulse.tracking.domain;

import com.teampulse.events.HabitEvents.TeamGoalSnapshot;
import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Local projection of a team goal (from {@code TeamGoal*} events) for activity validation. */
@Entity
@Table(name = "team_goal_ref")
public class TeamGoalRef extends BaseEntity {

    @Column(name = "node_path", nullable = false)
    private String nodePath;

    @Column(name = "activity_type", nullable = false, length = 40)
    private String activityType;

    @Column(name = "target_value", nullable = false)
    private BigDecimal targetValue;

    @Column(name = "period", nullable = false, length = 10)
    private String period;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "source_version", nullable = false)
    private long sourceVersion;

    protected TeamGoalRef() {
        // for JPA
    }

    public static TeamGoalRef from(TeamGoalSnapshot snapshot) {
        TeamGoalRef ref = new TeamGoalRef(snapshot.goalId());
        ref.copy(snapshot);
        return ref;
    }

    private TeamGoalRef(UUID goalId) {
        super(goalId);
    }

    /** @return {@code false} if the snapshot is stale */
    public boolean apply(TeamGoalSnapshot snapshot) {
        if (snapshot.version() <= sourceVersion) {
            return false;
        }
        copy(snapshot);
        return true;
    }

    private void copy(TeamGoalSnapshot s) {
        this.nodePath = s.nodePath();
        this.activityType = s.activityType();
        this.targetValue = s.targetValue();
        this.period = s.period();
        this.startDate = s.startDate();
        this.endDate = s.endDate();
        this.status = s.status();
        this.sourceVersion = s.version();
    }

    /** {@code true} if the goal is active and {@code day} lies within its window. */
    public boolean acceptsActivityOn(LocalDate day) {
        return "ACTIVE".equals(status) && !day.isBefore(startDate) && (endDate == null || !day.isAfter(endDate));
    }

    public String getNodePath() { return nodePath; }
    public String getActivityType() { return activityType; }
    public BigDecimal getTargetValue() { return targetValue; }
    public String getPeriod() { return period; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public String getStatus() { return status; }
}
