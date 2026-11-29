package com.teampulse.challenge.api;

import com.teampulse.challenge.application.ChallengeService;
import com.teampulse.challenge.application.ChallengeView;
import com.teampulse.challenge.domain.Challenge.ChallengeDefinition;
import com.teampulse.challenge.domain.ChallengeStatus;
import com.teampulse.challenge.domain.ScoringMetric;
import com.teampulse.security.NodeType;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.filter.DateRange;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Challenge lifecycle and listing (P4.1). */
@RestController
@RequestMapping("/api/v1/challenges")
public class ChallengeController {

    private final ChallengeService challenges;

    public ChallengeController(ChallengeService challenges) {
        this.challenges = challenges;
    }

    @GetMapping
    public CursorPage<ChallengeView> list(@RequestParam(defaultValue = "eligible") @Pattern(regexp = "eligible|managed") String view,
                                          @RequestParam(required = false) List<ChallengeStatus> status,
                                          @RequestParam(required = false) List<String> activityType,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                          @RequestParam(required = false) Integer limit,
                                          @RequestParam(required = false) String cursor) {
        return challenges.list("managed".equals(view), status, activityType, new DateRange(from, to),
                PageQuery.of(limit, cursor));
    }

    @PostMapping
    public ResponseEntity<ChallengeView> create(@Valid @RequestBody ChallengeRequest request) {
        ChallengeView created = challenges.create(request.scopeNodeId(), request.definition());
        return ResponseEntity.status(HttpStatus.CREATED).eTag(ETags.of(created.version())).body(created);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ChallengeView> get(@PathVariable UUID id) {
        ChallengeView view = challenges.get(id);
        return ResponseEntity.ok().eTag(ETags.of(view.version())).body(view);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ChallengeView> update(@PathVariable UUID id,
                                                @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                                @Valid @RequestBody ChallengeRequest request) {
        ChallengeView updated = challenges.update(id, ETags.requireVersion(ifMatch), request.definition());
        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(updated);
    }

    @PostMapping("/{id}/publish")
    public ChallengeView publish(@PathVariable UUID id) {
        return challenges.publish(id);
    }

    @PostMapping("/{id}/cancel")
    public ChallengeView cancel(@PathVariable UUID id) {
        return challenges.cancel(id);
    }

    public record ChallengeRequest(
            @NotNull UUID scopeNodeId,
            @NotBlank @Size(max = 120) String name,
            @Size(max = 2000) String description,
            @NotNull NodeType teamLevel,
            @NotEmpty Set<String> activityTypes,
            ScoringMetric metric,
            @DecimalMin(value = "0", inclusive = false) BigDecimal dailyCap,
            @DecimalMin(value = "0", inclusive = false) BigDecimal goalValue,
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate,
            @Min(5) Integer minTeamSize) {

        ChallengeDefinition definition() {
            return new ChallengeDefinition(name, description, teamLevel, activityTypes, metric, dailyCap, goalValue,
                    startDate, endDate, minTeamSize);
        }
    }
}
