package com.teampulse.habit.infrastructure.persistence;

import com.teampulse.habit.domain.TeamGoal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface TeamGoalRepository extends JpaRepository<TeamGoal, UUID>, JpaSpecificationExecutor<TeamGoal> {

    @Query("select g from TeamGoal g where g.status = com.teampulse.habit.domain.TeamGoalStatus.ACTIVE and g.nodeId = :nodeId")
    List<TeamGoal> findActiveByNode(@Param("nodeId") UUID nodeId);

    /** Keeps stored node paths current after a subtree move (tenant-filtered by Hibernate). */
    @Modifying
    @Query("""
            update TeamGoal g
               set g.nodePath = concat(:newPrefix, substring(g.nodePath, length(:oldPrefix) + 1))
             where g.nodePath = :oldPrefix or g.nodePath like concat(:oldPrefix, '/%')""")
    int rebaseNodePaths(@Param("oldPrefix") String oldPrefix, @Param("newPrefix") String newPrefix);
}
