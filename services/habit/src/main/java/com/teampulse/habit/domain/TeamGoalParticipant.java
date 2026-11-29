package com.teampulse.habit.domain;

import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/** Opt-in participation of an employee in a team goal (explicit join entity, no {@code @ManyToMany}). */
@Entity
@Table(name = "team_goal_participant")
public class TeamGoalParticipant extends BaseEntity {

    @Column(name = "goal_id", nullable = false, updatable = false)
    private UUID goalId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    protected TeamGoalParticipant() {
        // for JPA
    }

    public TeamGoalParticipant(UUID goalId, UUID employeeId) {
        this.goalId = goalId;
        this.employeeId = employeeId;
    }

    public UUID getGoalId() {
        return goalId;
    }

    public UUID getEmployeeId() {
        return employeeId;
    }
}
