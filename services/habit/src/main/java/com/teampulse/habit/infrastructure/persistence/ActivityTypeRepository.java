package com.teampulse.habit.infrastructure.persistence;

import com.teampulse.habit.domain.ActivityType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityTypeRepository extends JpaRepository<ActivityType, UUID> {

    Optional<ActivityType> findByCode(String code);

    List<ActivityType> findAllByOrderByCodeAsc();

    List<ActivityType> findByActiveTrueOrderByCodeAsc();

    boolean existsByCode(String code);
}
