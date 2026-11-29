package com.teampulse.tracking.api;

import com.teampulse.persistence.idempotency.IdempotencyStore;
import com.teampulse.persistence.idempotency.IdempotentResult;
import com.teampulse.tracking.application.ActivityService;
import com.teampulse.tracking.application.ActivityService.ActivityView;
import com.teampulse.tracking.application.ActivityService.LogActivity;
import com.teampulse.tracking.domain.ActivitySource;
import com.teampulse.web.filter.DateRange;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Activity capture and history (P3.2, P3.6). Self only. */
@RestController
@RequestMapping("/api/v1")
public class ActivityController {

    private final ActivityService activities;

    public ActivityController(ActivityService activities) {
        this.activities = activities;
    }

    /** Requires {@code Idempotency-Key}; a replay answers with the original status and body. */
    @PostMapping("/activities")
    public ResponseEntity<ActivityView> log(@RequestHeader(value = IdempotencyStore.HEADER, required = false) String key,
                                            @Valid @RequestBody LogActivityRequest r) {
        IdempotentResult<ActivityView> result = activities.log(new LogActivity(r.habitId(), r.teamGoalId(),
                r.activityType(), r.quantity(), r.unit(), r.occurredAt(), r.source()), key);
        return ResponseEntity.status(result.status()).header("Idempotent-Replayed", Boolean.toString(result.replayed()))
                .body(result.body());
    }

    @DeleteMapping("/activities/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void retract(@PathVariable UUID id) {
        activities.retract(id);
    }

    @GetMapping("/me/activities")
    public CursorPage<ActivityView> history(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) List<String> activityType,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String cursor) {
        return activities.history(new DateRange(from, to), activityType, PageQuery.of(limit, cursor));
    }

    public record LogActivityRequest(
            UUID habitId,
            UUID teamGoalId,
            @NotBlank String activityType,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @NotBlank String unit,
            @NotNull Instant occurredAt,
            ActivitySource source) {
    }
}
