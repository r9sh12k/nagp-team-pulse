package com.teampulse.challenge.infrastructure.persistence;

import com.teampulse.challenge.domain.Enrollment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EnrollmentRepository extends JpaRepository<Enrollment, UUID> {

    @Query("""
            select e from Enrollment e
            where e.challengeId = :challengeId and e.employeeId = :employeeId
              and e.status = com.teampulse.challenge.domain.EnrollmentStatus.ACTIVE""")
    Optional<Enrollment> findActive(@Param("challengeId") UUID challengeId, @Param("employeeId") UUID employeeId);

    /** Active members of the given teams, used for TEAM_PODIUM badges at close-out. */
    @Query("""
            select e.employeeId from Enrollment e
            where e.challengeId = :challengeId and e.teamNodeId in :teams
              and e.status = com.teampulse.challenge.domain.EnrollmentStatus.ACTIVE""")
    List<UUID> findMemberIds(@Param("challengeId") UUID challengeId, @Param("teams") Collection<UUID> teams);

    List<Enrollment> findByEmployeeId(UUID employeeId);

    /** Is this alias already shown on the challenge's individual board for someone else? (case-insensitive) */
    @Query("""
            select count(e) > 0 from Enrollment e
            where e.challengeId = :challengeId and e.employeeId <> :employeeId and e.leaderboardOptIn = true
              and lower(e.alias) = lower(:alias)
              and e.status = com.teampulse.challenge.domain.EnrollmentStatus.ACTIVE""")
    boolean aliasTaken(@Param("challengeId") UUID challengeId, @Param("employeeId") UUID employeeId,
                       @Param("alias") String alias);
}
