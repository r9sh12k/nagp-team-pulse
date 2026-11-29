package com.teampulse.challenge.application;

import com.teampulse.challenge.application.port.ChallengeReadModel;
import com.teampulse.challenge.domain.Challenge;
import com.teampulse.challenge.domain.ChallengeResult;
import com.teampulse.challenge.domain.ChallengeStatus;
import com.teampulse.challenge.domain.TeamLeaderboard;
import com.teampulse.challenge.domain.TeamLeaderboard.TeamStanding;
import com.teampulse.challenge.infrastructure.persistence.ChallengeRepository;
import com.teampulse.challenge.infrastructure.persistence.ChallengeResultRepository;
import com.teampulse.challenge.infrastructure.persistence.EnrollmentRepository;
import com.teampulse.events.ChallengeEvents.ChallengeCompleted;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * Hourly close-out (P4.6, ADR-021): starts published challenges whose window opened and closes active
 * challenges once their last day has ended in <em>every</em> timezone (UTC-12) plus a 24 h grace period
 * for late events. Each challenge is processed in its own tenant and transaction, so a failure affects
 * one challenge only; a tick delivered twice closes each challenge once (status check).
 */
@Service
public class CloseOutService {

    private static final Logger log = LoggerFactory.getLogger(CloseOutService.class);
    private static final int PODIUM_SIZE = 3;

    private final ChallengeRepository challenges;
    private final ChallengeService lifecycle;
    private final ChallengeResultRepository results;
    private final EnrollmentRepository enrollments;
    private final ChallengeReadModel readModel;
    private final OutboxWriter outbox;
    private final JsonMapper jsonMapper;
    private final TransactionTemplate perChallengeTx;
    private final TransactionTemplate readTx;
    private final Clock clock;

    public CloseOutService(ChallengeRepository challenges, ChallengeService lifecycle, ChallengeResultRepository results,
                           EnrollmentRepository enrollments, ChallengeReadModel readModel, OutboxWriter outbox,
                           JsonMapper jsonMapper, PlatformTransactionManager txManager, Clock clock) {
        this.challenges = challenges;
        this.lifecycle = lifecycle;
        this.results = results;
        this.enrollments = enrollments;
        this.readModel = readModel;
        this.outbox = outbox;
        this.jsonMapper = jsonMapper;
        this.perChallengeTx = new TransactionTemplate(txManager);
        this.perChallengeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTx.setReadOnly(true);
        this.clock = clock;
    }

    /** Runs one tick across all tenants. */
    public void onTick() {
        List<Due> due = TenantContext.callAsSystem(() -> readTx.execute(status ->
                challenges.findByStatusIn(EnumSet.of(ChallengeStatus.PUBLISHED, ChallengeStatus.ACTIVE)).stream()
                        .map(c -> new Due(c.getId(), c.getOrgId()))
                        .toList()));
        for (Due d : due == null ? List.<Due>of() : due) {
            try {
                TenantContext.runInTenant(d.orgId(), () -> perChallengeTx.executeWithoutResult(s -> process(d.challengeId())));
            } catch (RuntimeException ex) {
                log.error("Close-out failed for challenge {}; will retry on the next tick", d.challengeId(), ex);
            }
        }
    }

    private void process(UUID challengeId) {
        Challenge challenge = challenges.findById(challengeId).orElseThrow();
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        lifecycle.activate(challenge, todayUtc);
        if (challenge.getStatus() == ChallengeStatus.ACTIVE && !clock.instant().isBefore(closeAt(challenge.getEndDate()))) {
            complete(challenge);
        }
    }

    /** End of the last day in UTC-12 (the latest timezone) plus the 24 h grace period. */
    static Instant closeAt(LocalDate endDate) {
        return endDate.plusDays(1).atTime(LocalTime.MIDNIGHT).toInstant(ZoneOffset.ofHours(-12)).plusSeconds(24 * 3600);
    }

    private void complete(Challenge challenge) {
        List<TeamStanding> standings = TeamLeaderboard.rank(readModel.teamTotals(challenge.getId()),
                challenge.getMinTeamSize());
        List<UUID> podium = standings.stream().filter(TeamStanding::enoughParticipants).limit(PODIUM_SIZE)
                .map(TeamStanding::teamNodeId).toList();
        List<UUID> podiumMembers = podium.isEmpty() ? List.of() : enrollments.findMemberIds(challenge.getId(), podium);

        results.save(new ChallengeResult(challenge.getId(), jsonMapper.writeValueAsString(standings)));
        challenge.complete();
        challenges.flush();
        outbox.append(new ChallengeCompleted(ChallengeView.snapshot(challenge), podium, podiumMembers));
        log.info("Challenge {} completed with {} ranked teams", challenge.getId(), podium.size());
    }

    private record Due(UUID challengeId, UUID orgId) {
    }
}
