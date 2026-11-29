package com.teampulse.insight.api;

import com.teampulse.insight.application.TrendService;
import com.teampulse.insight.application.TrendService.ChildBreakdown;
import com.teampulse.insight.application.TrendService.PersonalPoint;
import com.teampulse.insight.application.TrendService.TeamGoalProgress;
import com.teampulse.insight.domain.KAnonymity.ShownCell;
import com.teampulse.web.filter.DateRange;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Insight API (Backend.md §8.2). Personal endpoints derive the subject from the token; node endpoints
 * return aggregates only — the response types have no field that could hold an employee identifier
 * (rule P5).
 */
@RestController
@RequestMapping("/api/v1")
public class InsightController {

    private final TrendService trends;

    public InsightController(TrendService trends) {
        this.trends = trends;
    }

    @GetMapping("/me/insights/trends")
    public List<PersonalPoint> myTrends(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String activityType,
            @RequestParam(defaultValue = "day") String granularity) {
        return trends.personalTrend(new DateRange(from, to), activityType, granularity);
    }

    @GetMapping("/insights/nodes/{id}/trends")
    public List<ShownCell> nodeTrends(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String activityType,
            @RequestParam(defaultValue = "day") String granularity) {
        return trends.nodeTrend(id, new DateRange(from, to), activityType, granularity);
    }

    @GetMapping("/insights/nodes/{id}/children")
    public List<ChildBreakdown> children(@PathVariable UUID id, @RequestParam String period,
                                         @RequestParam(required = false) String activityType,
                                         @RequestParam(defaultValue = "month") String granularity) {
        return trends.children(id, period, activityType, granularity);
    }

    @GetMapping("/insights/team-goals/{id}/progress")
    public TeamGoalProgress teamGoalProgress(@PathVariable UUID id,
                                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return trends.teamGoalProgress(id, date);
    }
}
