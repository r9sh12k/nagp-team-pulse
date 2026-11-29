package com.teampulse.challenge.application;

import com.teampulse.challenge.domain.Challenge;
import com.teampulse.challenge.domain.Enrollment;
import com.teampulse.challenge.domain.TeamAssignment;
import com.teampulse.challenge.infrastructure.persistence.EnrollmentRepository;
import com.teampulse.events.ChallengeEvents.ChallengeJoined;
import com.teampulse.events.ChallengeEvents.ChallengeLeft;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.idempotency.IdempotencyStore;
import com.teampulse.persistence.idempotency.IdempotentResult;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Joining and leaving challenges (P4.2, case-study step ①). Eligibility = home path under the challenge
 * scope and status PUBLISHED/ACTIVE; ineligible callers get 404 so other teams' challenges stay hidden.
 */
@Service
@Transactional
public class EnrollmentService {

    static final String IDEMPOTENCY_SCOPE = "enrollments.create";

    private final ChallengeService challenges;
    private final EnrollmentRepository enrollments;
    private final IdempotencyStore idempotency;
    private final OutboxWriter outbox;
    private final Clock clock;
    private final Counter joins;

    public EnrollmentService(ChallengeService challenges, EnrollmentRepository enrollments,
                             IdempotencyStore idempotency, OutboxWriter outbox, Clock clock, MeterRegistry meters) {
        this.challenges = challenges;
        this.enrollments = enrollments;
        this.idempotency = idempotency;
        this.outbox = outbox;
        this.clock = clock;
        this.joins = meters.counter("challenge_joins_total");
    }

    /** Joins once per {@code Idempotency-Key}; joining an already joined challenge returns the enrollment. */
    public IdempotentResult<EnrollmentView> join(UUID challengeId, JoinRequest request, String idempotencyKey) {
        TeamPulsePrincipal me = CurrentUser.require();
        return idempotency.execute(IDEMPOTENCY_SCOPE, me.employeeId(), idempotencyKey,
                new KeyedJoin(challengeId, request), EnrollmentView.class, HttpStatus.CREATED.value(),
                () -> doJoin(challengeId, request, me));
    }

    private EnrollmentView doJoin(UUID challengeId, JoinRequest request, TeamPulsePrincipal me) {
        Challenge challenge = requireEligible(challengeId, me);
        return enrollments.findActive(challengeId, me.employeeId()).map(EnrollmentView::of).orElseGet(() -> {
            TeamAssignment team = TeamAssignment.resolve(me.homePath(), challenge.getTeamLevel())
                    .orElseThrow(() -> new ConflictException("You are not assigned to a team at level "
                            + challenge.getTeamLevel() + " for this challenge"));
            requireFreeAlias(challengeId, me, request);
            Enrollment enrollment = enrollments.save(new Enrollment(challengeId, me.employeeId(), team,
                    request.alias(), request.leaderboardOptIn()));
            outbox.append(joined(enrollment, me));
            joins.increment();
            return EnrollmentView.of(enrollment);
        });
    }

    /** Changes alias / opt-in; re-published as {@code ChallengeJoined}, which consumers apply as an upsert. */
    public EnrollmentView updateMine(UUID challengeId, JoinRequest request) {
        TeamPulsePrincipal me = CurrentUser.require();
        Enrollment enrollment = requireMine(challengeId, me);
        requireFreeAlias(challengeId, me, request);
        enrollment.changeVisibility(request.alias(), request.leaderboardOptIn());
        outbox.append(joined(enrollment, me));
        return EnrollmentView.of(enrollment);
    }

    /** Leaving is possible until the challenge ends (P4.2: leave after end → 409). */
    public void leave(UUID challengeId) {
        TeamPulsePrincipal me = CurrentUser.require();
        Enrollment enrollment = requireMine(challengeId, me);
        Challenge challenge = challenges.requireVisible(challengeId);
        if (!challenge.getStatus().isJoinable() || LocalDate.now(clock).isAfter(challenge.getEndDate())) {
            throw new ConflictException("The challenge has ended; enrollments are final");
        }
        enrollment.leave(clock.instant());
        outbox.append(new ChallengeLeft(challengeId, me.employeeId(), enrollment.getTeamNodeId()));
    }

    /**
     * Two people under one alias on the individual board would be indistinguishable (and one could pose as the
     * other). The partial unique index uq_enrollment_alias backs this check under concurrency.
     */
    private void requireFreeAlias(UUID challengeId, TeamPulsePrincipal me, JoinRequest request) {
        if (request.leaderboardOptIn() && request.alias() != null && !request.alias().isBlank()
                && enrollments.aliasTaken(challengeId, me.employeeId(), request.alias().trim())) {
            throw new ConflictException("That alias is already taken in this challenge");
        }
    }

    private Challenge requireEligible(UUID challengeId, TeamPulsePrincipal me) {
        Challenge challenge = challenges.requireVisible(challengeId);
        if (!challenge.getStatus().isJoinable() || !me.isHomedUnder(challenge.getScopePath())) {
            throw ResourceNotFoundException.of("Challenge", challengeId);
        }
        return challenge;
    }

    private Enrollment requireMine(UUID challengeId, TeamPulsePrincipal me) {
        return enrollments.findActive(challengeId, me.employeeId())
                .orElseThrow(() -> ResourceNotFoundException.of("Enrollment", challengeId));
    }

    private static ChallengeJoined joined(Enrollment e, TeamPulsePrincipal me) {
        return new ChallengeJoined(e.getChallengeId(), e.getEmployeeId(), e.getTeamNodeId(), e.getTeamNodePath(),
                e.getAlias(), e.isLeaderboardOptIn(), me.timezone().getId());
    }

    /** Join / update body. */
    public record JoinRequest(String alias, boolean leaderboardOptIn) {
    }

    /** Hashed for idempotency: the same key for another challenge is a different request. */
    private record KeyedJoin(UUID challengeId, JoinRequest request) {
    }

    public record EnrollmentView(UUID challengeId, UUID teamNodeId, String alias, boolean leaderboardOptIn,
                                 String status) {
        static EnrollmentView of(Enrollment e) {
            return new EnrollmentView(e.getChallengeId(), e.getTeamNodeId(), e.getAlias(), e.isLeaderboardOptIn(),
                    e.getStatus().name());
        }
    }
}
