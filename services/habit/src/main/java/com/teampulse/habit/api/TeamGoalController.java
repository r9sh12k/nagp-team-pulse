package com.teampulse.habit.api;

import com.teampulse.habit.application.TeamGoalService;
import com.teampulse.habit.application.TeamGoalService.CreateTeamGoal;
import com.teampulse.habit.application.TeamGoalService.TeamGoalView;
import com.teampulse.habit.application.TeamGoalService.UpdateTeamGoal;
import com.teampulse.habit.domain.HabitPeriod;
import com.teampulse.habit.domain.TeamGoalStatus;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Team goals (P2.3): members join/leave; TEAM_LEAD/MANAGER/WELLNESS_ADMIN manage within their grants. */
@RestController
@RequestMapping("/api/v1/team-goals")
public class TeamGoalController {

    private final TeamGoalService teamGoals;

    public TeamGoalController(TeamGoalService teamGoals) {
        this.teamGoals = teamGoals;
    }

    @GetMapping
    public CursorPage<TeamGoalView> list(@RequestParam(required = false) UUID nodeId,
                                         @RequestParam(required = false) List<TeamGoalStatus> status,
                                         @RequestParam(required = false) Integer limit,
                                         @RequestParam(required = false) String cursor) {
        return teamGoals.list(nodeId, status, PageQuery.of(limit, cursor));
    }

    @PostMapping
    public ResponseEntity<TeamGoalView> create(@Valid @RequestBody CreateTeamGoalRequest r) {
        TeamGoalView created = teamGoals.create(new CreateTeamGoal(r.nodeId(), r.name(), r.activityType(),
                r.targetValue(), r.period(), r.startDate(), r.endDate()));
        return ResponseEntity.status(HttpStatus.CREATED).eTag(ETags.of(created.version())).body(created);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<TeamGoalView> update(@PathVariable UUID id,
                                               @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                               @Valid @RequestBody UpdateTeamGoalRequest r) {
        TeamGoalView updated = teamGoals.update(id, ETags.requireVersion(ifMatch),
                new UpdateTeamGoal(r.name(), r.targetValue(), r.period(), r.endDate()));
        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@PathVariable UUID id) {
        teamGoals.archive(id);
    }

    @PostMapping("/{id}/participants/me")
    public TeamGoalView join(@PathVariable UUID id) {
        return teamGoals.join(id);
    }

    @DeleteMapping("/{id}/participants/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@PathVariable UUID id) {
        teamGoals.leave(id);
    }

    public record CreateTeamGoalRequest(
            @NotNull UUID nodeId,
            @NotBlank @Size(max = 100) String name,
            @NotBlank String activityType,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal targetValue,
            HabitPeriod period,
            @NotNull LocalDate startDate,
            LocalDate endDate) {
    }

    public record UpdateTeamGoalRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal targetValue,
            HabitPeriod period,
            LocalDate endDate) {
    }
}
