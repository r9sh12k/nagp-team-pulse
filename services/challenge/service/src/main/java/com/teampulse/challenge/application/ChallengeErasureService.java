package com.teampulse.challenge.application;

import com.teampulse.challenge.domain.Enrollment;
import com.teampulse.challenge.infrastructure.persistence.EnrollmentRepository;
import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.messaging.outbox.OutboxWriter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * challenge-service's erasure step (ADR-030): aliases (the only personal attribute) are removed; the
 * enrollment rows stay anonymous so team aggregates and results remain correct.
 */
@Service
public class ChallengeErasureService {

    static final String SERVICE_NAME = "challenge-service";

    private final EnrollmentRepository enrollments;
    private final OutboxWriter outbox;

    public ChallengeErasureService(EnrollmentRepository enrollments, OutboxWriter outbox) {
        this.enrollments = enrollments;
        this.outbox = outbox;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void erase(UUID employeeId) {
        enrollments.findByEmployeeId(employeeId).forEach(Enrollment::anonymize);
        outbox.append(new ErasureCompleted(employeeId, SERVICE_NAME));
    }
}
