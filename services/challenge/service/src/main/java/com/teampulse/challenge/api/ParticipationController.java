package com.teampulse.challenge.api;

import com.teampulse.challenge.application.EnrollmentService;
import com.teampulse.challenge.application.EnrollmentService.EnrollmentView;
import com.teampulse.challenge.application.EnrollmentService.JoinRequest;
import com.teampulse.challenge.application.LeaderboardService;
import com.teampulse.challenge.application.LeaderboardService.MyProgress;
import com.teampulse.challenge.application.LeaderboardService.TeamBoard;
import com.teampulse.challenge.application.port.ChallengeReadModel.AwardedBadge;
import com.teampulse.challenge.application.port.ChallengeReadModel.IndividualEntry;
import com.teampulse.persistence.idempotency.IdempotencyStore;
import com.teampulse.persistence.idempotency.IdempotentResult;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Enrollment, leaderboards, personal progress and badges (P4.2, P4.4, P4.5). */
@RestController
@RequestMapping("/api/v1")
public class ParticipationController {

    private final EnrollmentService enrollments;
    private final LeaderboardService leaderboards;

    public ParticipationController(EnrollmentService enrollments, LeaderboardService leaderboards) {
        this.enrollments = enrollments;
        this.leaderboards = leaderboards;
    }

    @PostMapping("/challenges/{id}/enrollments")
    public ResponseEntity<EnrollmentView> join(@PathVariable UUID id,
                                               @RequestHeader(value = IdempotencyStore.HEADER, required = false) String key,
                                               @Valid @RequestBody VisibilityRequest request) {
        IdempotentResult<EnrollmentView> result = enrollments.join(id, request.toJoin(), key);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PatchMapping("/challenges/{id}/enrollments/me")
    public EnrollmentView updateMine(@PathVariable UUID id, @Valid @RequestBody VisibilityRequest request) {
        return enrollments.updateMine(id, request.toJoin());
    }

    @DeleteMapping("/challenges/{id}/enrollments/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable UUID id) {
        enrollments.leave(id);
    }

    /** {@code type=team} (default) or {@code type=individual} (opted-in aliases only). */
    @GetMapping("/challenges/{id}/leaderboard")
    public LeaderboardResponse leaderboard(@PathVariable UUID id, @RequestParam(defaultValue = "team") String type,
                                           @RequestParam(required = false) Integer limit) {
        return switch (type) {
            case "team" -> LeaderboardResponse.team(leaderboards.teamBoard(id));
            case "individual" -> LeaderboardResponse.individual(leaderboards.individualBoard(id, limit));
            default -> throw new InvalidRequestException("type", "type must be team or individual");
        };
    }

    @GetMapping("/challenges/{id}/progress/me")
    public MyProgress myProgress(@PathVariable UUID id) {
        return leaderboards.myProgress(id);
    }

    @GetMapping("/me/badges")
    public List<AwardedBadge> myBadges() {
        return leaderboards.myBadges();
    }

    public record VisibilityRequest(@Size(max = 40) String alias, boolean leaderboardOptIn) {
        JoinRequest toJoin() {
            return new JoinRequest(alias, leaderboardOptIn);
        }
    }

    /**
     * Leaderboard of either type; exactly one of {@code team} / {@code individuals} is set, matching
     * {@code type}, so the SPA's leaderboard table binds to one response shape.
     */
    public record LeaderboardResponse(String type, TeamBoard team, List<IndividualEntry> individuals) {
        static LeaderboardResponse team(TeamBoard board) {
            return new LeaderboardResponse("team", board, null);
        }

        static LeaderboardResponse individual(List<IndividualEntry> entries) {
            return new LeaderboardResponse("individual", null, entries);
        }
    }
}
