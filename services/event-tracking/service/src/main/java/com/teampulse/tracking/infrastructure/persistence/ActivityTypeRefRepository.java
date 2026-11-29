package com.teampulse.tracking.infrastructure.persistence;

import com.teampulse.tracking.domain.ActivityTypeRef;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ActivityTypeRefRepository extends JpaRepository<ActivityTypeRef, UUID> {

    Optional<ActivityTypeRef> findByCode(String code);
}
