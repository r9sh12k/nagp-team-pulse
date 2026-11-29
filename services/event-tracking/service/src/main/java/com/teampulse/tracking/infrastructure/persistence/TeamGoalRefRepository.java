package com.teampulse.tracking.infrastructure.persistence;

import com.teampulse.tracking.domain.TeamGoalRef;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TeamGoalRefRepository extends JpaRepository<TeamGoalRef, UUID> {
}
