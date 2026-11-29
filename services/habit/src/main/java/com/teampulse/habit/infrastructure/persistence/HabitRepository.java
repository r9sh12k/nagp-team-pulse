package com.teampulse.habit.infrastructure.persistence;

import com.teampulse.habit.domain.Habit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface HabitRepository extends JpaRepository<Habit, UUID>, JpaSpecificationExecutor<Habit> {

    /** Owner-scoped lookup: a foreign habit is reported exactly like a missing one (rule P1). */
    Optional<Habit> findByIdAndOwnerId(UUID id, UUID ownerId);

    @Modifying
    @Query("delete from Habit h where h.ownerId = :ownerId")
    int deleteByOwner(@Param("ownerId") UUID ownerId);
}
