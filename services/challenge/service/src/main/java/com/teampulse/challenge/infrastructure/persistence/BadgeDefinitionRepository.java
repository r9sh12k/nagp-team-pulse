package com.teampulse.challenge.infrastructure.persistence;

import com.teampulse.challenge.domain.BadgeDefinition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BadgeDefinitionRepository extends JpaRepository<BadgeDefinition, UUID> {

    Optional<BadgeDefinition> findByCode(String code);

    List<BadgeDefinition> findAllByOrderByCodeAsc();

    List<BadgeDefinition> findByActiveTrueOrderByCodeAsc();
}
