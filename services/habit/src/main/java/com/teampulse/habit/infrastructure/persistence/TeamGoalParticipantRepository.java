package com.teampulse.habit.infrastructure.persistence;

import com.teampulse.habit.domain.TeamGoalParticipant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface TeamGoalParticipantRepository extends JpaRepository<TeamGoalParticipant, UUID> {

    Optional<TeamGoalParticipant> findByGoalIdAndEmployeeId(UUID goalId, UUID employeeId);

    long countByGoalId(UUID goalId);

    @Modifying
    @Query("delete from TeamGoalParticipant p where p.employeeId = :employeeId")
    int deleteByEmployee(@Param("employeeId") UUID employeeId);
}
