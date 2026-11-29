package com.teampulse.habit.api;

import com.teampulse.habit.application.ActivityTypeService;
import com.teampulse.habit.application.ActivityTypeService.ActivityTypeView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/** Activity type catalog (P2.1): read for all, write for WELLNESS_ADMIN. */
@RestController
@RequestMapping("/api/v1/activity-types")
public class ActivityTypeController {

    private final ActivityTypeService catalog;

    public ActivityTypeController(ActivityTypeService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public List<ActivityTypeView> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return catalog.list(includeInactive);
    }

    @PutMapping("/{code}")
    @PreAuthorize("@authz.canAnywhere(T(com.teampulse.security.Permission).CATALOG_MANAGE)")
    public ActivityTypeView upsert(@PathVariable @Pattern(regexp = "[A-Z][A-Z0-9_]{1,39}") String code,
                                   @Valid @RequestBody ActivityTypeRequest request) {
        return catalog.upsert(code, new ActivityTypeView(code, request.name(), request.unit(), request.maxPerEvent(),
                request.maxPerDay(), request.sensitive(), request.active()));
    }

    public record ActivityTypeRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Pattern(regexp = "[A-Z_]{1,20}") String unit,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal maxPerEvent,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal maxPerDay,
            boolean sensitive,
            boolean active) {
    }
}
