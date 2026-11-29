package com.teampulse.challenge.infrastructure.persistence;

import com.teampulse.challenge.domain.ChallengeResult;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ChallengeResultRepository extends JpaRepository<ChallengeResult, UUID> {

    Optional<ChallengeResult> findByChallengeId(UUID challengeId);
}
