package com.teampulse.habit.api;

import com.teampulse.habit.application.HabitService;
import com.teampulse.habit.application.HabitService.HabitCommand;
import com.teampulse.habit.application.HabitService.HabitView;
import com.teampulse.habit.domain.HabitPeriod;
import com.teampulse.habit.domain.HabitStatus;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.filter.DateRange;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Private habits (P2.2): self only; foreign ids answer 404. */
@RestController
@RequestMapping("/api/v1/habits")
public class HabitController {

    private final HabitService habits;

    public HabitController(HabitService habits) {
        this.habits = habits;
    }

    @GetMapping
    public CursorPage<HabitView> list(@RequestParam(required = false) List<String> activityType,
                                      @RequestParam(required = false) List<HabitStatus> status,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam(required = false) String q,
                                      @RequestParam(required = false) Integer limit,
                                      @RequestParam(required = false) String cursor) {
        return habits.list(activityType, status, new DateRange(from, to), q, PageQuery.of(limit, cursor));
    }

    @PostMapping
    public ResponseEntity<HabitView> create(@Valid @RequestBody CreateHabitRequest request) {
        HabitView created = habits.create(new HabitCommand(request.name(), request.activityType(), request.targetValue(),
                request.period(), request.scheduleDays(), request.reminderTime(), null));
        return ResponseEntity.status(HttpStatus.CREATED).eTag(ETags.of(created.version())).body(created);
    }

    @GetMapping("/{id}")
    public ResponseEntity<HabitView> get(@PathVariable UUID id) {
        HabitView view = habits.get(id);
        return ResponseEntity.ok().eTag(ETags.of(view.version())).body(view);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<HabitView> update(@PathVariable UUID id,
                                            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                            @Valid @RequestBody UpdateHabitRequest request) {
        HabitView updated = habits.update(id, ETags.requireVersion(ifMatch), new HabitCommand(request.name(), null,
                request.targetValue(), request.period(), request.scheduleDays(), request.reminderTime(), request.status()));
        return ResponseEntity.ok().eTag(ETags.of(updated.version())).body(updated);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(@PathVariable UUID id) {
        habits.archive(id);
    }

    public record CreateHabitRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank String activityType,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal targetValue,
            HabitPeriod period,
            Set<DayOfWeek> scheduleDays,
            LocalTime reminderTime) {
    }

    /** PATCH body: all fields required except status, so the full new state is explicit. */
    public record UpdateHabitRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal targetValue,
            HabitPeriod period,
            Set<DayOfWeek> scheduleDays,
            LocalTime reminderTime,
            HabitStatus status) {
    }
}
