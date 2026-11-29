package com.teampulse.challenge.application;

import com.teampulse.challenge.application.port.ChallengeReadModel;
import com.teampulse.challenge.application.port.ChallengeReadModel.AwardedBadge;
import com.teampulse.challenge.application.port.ChallengeReadModel.IndividualEntry;
import com.teampulse.challenge.domain.Challenge;
import com.teampulse.challenge.domain.Enrollment;
import com.teampulse.challenge.domain.TeamLeaderboard;
import com.teampulse.challenge.domain.TeamLeaderboard.TeamStanding;
import com.teampulse.challenge.infrastructure.persistence.EnrollmentRepository;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Leaderboards and personal challenge progress (P4.4). Team boards are cached for 15 s per task
 * (Backend.md §9.2 fallback "leaderboard cache") because every participant polls them.
 */
@Service
@Transactional(readOnly = true)
public class LeaderboardService {

    static final Duration CACHE_TTL = Duration.ofSeconds(15);
    static final int MAX_INDIVIDUAL_LIMIT = 100;

    private final ChallengeService challenges;
    private final EnrollmentRepository enrollments;
    private final ChallengeReadModel readModel;
    private final Clock clock;
    private final Map<UUID, Cached<List<TeamStanding>>> teamBoards = new ConcurrentHashMap<>();

    public LeaderboardService(ChallengeService challenges, EnrollmentRepository enrollments,
                              ChallengeReadModel readModel, Clock clock) {
        this.challenges = challenges;
        this.enrollments = enrollments;
        this.readModel = readModel;
        this.clock = clock;
    }

    /** Team board with the caller's team marked; teams below k are shown as "not enough participants". */
    public TeamBoard teamBoard(UUID challengeId) {
        Challenge challenge = challenges.requireVisible(challengeId);
        List<TeamStanding> standings = cached(challengeId,
                () -> TeamLeaderboard.rank(readModel.teamTotals(challengeId), challenge.getMinTeamSize()));
        UUID myTeam = enrollments.findActive(challengeId, CurrentUser.require().employeeId())
                .map(Enrollment::getTeamNodeId).orElse(null);
        return new TeamBoard(standings, myTeam);
    }

    /** Opted-in participants only, by alias (privacy rule P3). */
    public List<IndividualEntry> individualBoard(UUID challengeId, Integer limit) {
        challenges.requireVisible(challengeId);
        int effective = limit == null ? 20 : limit;
        if (effective < 1 || effective > MAX_INDIVIDUAL_LIMIT) {
            throw new InvalidRequestException("limit", "limit must be between 1 and " + MAX_INDIVIDUAL_LIMIT);
        }
        return readModel.topIndividuals(challengeId, effective);
    }

    /** The caller's own points; 404 when not enrolled. */
    public MyProgress myProgress(UUID challengeId) {
        TeamPulsePrincipal me = CurrentUser.require();
        Enrollment enrollment = enrollments.findActive(challengeId, me.employeeId())
                .orElseThrow(() -> ResourceNotFoundException.of("Enrollment", challengeId));
        Challenge challenge = challenges.requireVisible(challengeId);
        BigDecimal points = readModel.individualPoints(challengeId, me.employeeId()).orElse(BigDecimal.ZERO);
        Integer percent = challenge.getGoalValue() == null || challenge.getGoalValue().signum() == 0 ? null
                : points.multiply(BigDecimal.valueOf(100)).divide(challenge.getGoalValue(), 0, java.math.RoundingMode.DOWN)
                .min(BigDecimal.valueOf(100)).intValue();
        return new MyProgress(challengeId, enrollment.getTeamNodeId(), points, percent);
    }

    public List<AwardedBadge> myBadges() {
        return readModel.badges(CurrentUser.require().employeeId());
    }

    private List<TeamStanding> cached(UUID challengeId, Supplier<List<TeamStanding>> loader) {
        long now = clock.millis();
        Cached<List<TeamStanding>> entry = teamBoards.get(challengeId);
        if (entry != null && entry.expiresAt() > now) {
            return entry.value();
        }
        List<TeamStanding> fresh = loader.get();
        teamBoards.put(challengeId, new Cached<>(fresh, now + CACHE_TTL.toMillis()));
        return fresh;
    }

    private record Cached<T>(T value, long expiresAt) {
    }

    public record TeamBoard(List<TeamStanding> standings, UUID myTeamNodeId) {
    }

    public record MyProgress(UUID challengeId, UUID teamNodeId, BigDecimal points, Integer progressPercent) {
    }
}
