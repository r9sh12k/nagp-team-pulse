package com.teampulse.challenge.infrastructure.persistence;

import com.teampulse.challenge.domain.Challenge;
import com.teampulse.challenge.domain.ChallengeStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ChallengeRepository extends JpaRepository<Challenge, UUID>, JpaSpecificationExecutor<Challenge> {

    List<Challenge> findByStatusIn(Collection<ChallengeStatus> statuses);

    /** Keeps scope paths current after a subtree move (tenant-filtered by Hibernate). */
    @Modifying
    @Query("""
            update Challenge c
               set c.scopePath = concat(:newPrefix, substring(c.scopePath, length(:oldPrefix) + 1))
             where c.scopePath = :oldPrefix or c.scopePath like concat(:oldPrefix, '/%')""")
    int rebaseScopePaths(@Param("oldPrefix") String oldPrefix, @Param("newPrefix") String newPrefix);
}
