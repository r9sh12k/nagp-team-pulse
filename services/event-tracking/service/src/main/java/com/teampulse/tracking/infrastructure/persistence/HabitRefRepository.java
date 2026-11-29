package com.teampulse.tracking.infrastructure.persistence;

import com.teampulse.tracking.domain.HabitRef;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface HabitRefRepository extends JpaRepository<HabitRef, UUID> {

    @Query("select h from HabitRef h where h.ownerId = :ownerId and h.status = 'ACTIVE' order by h.createdAt")
    List<HabitRef> findActiveByOwner(@Param("ownerId") UUID ownerId);

    @Modifying
    @Query("delete from HabitRef h where h.ownerId = :ownerId")
    int deleteByOwner(@Param("ownerId") UUID ownerId);
}
