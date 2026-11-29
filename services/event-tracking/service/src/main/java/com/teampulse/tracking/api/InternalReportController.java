package com.teampulse.tracking.api;

import com.teampulse.tracking.application.DailyCountsService;
import com.teampulse.tracking.application.DailyCountsService.PathCount;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read-only reporting endpoint for insight-service's reconciliation (P5.4); client credentials with
 * {@code internal:tracking.read} only. Returns counts per org path — never per person.
 */
@RestController
@RequestMapping("/internal/v1/reports")
public class InternalReportController {

    private final DailyCountsService counts;

    public InternalReportController(DailyCountsService counts) {
        this.counts = counts;
    }

    @GetMapping("/daily-counts")
    @PreAuthorize("hasAuthority('SCOPE_internal:tracking.read')")
    public List<PathCount> dailyCounts(@RequestHeader("X-Org-Id") UUID orgId,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return counts.countsFor(orgId, date);
    }
}
