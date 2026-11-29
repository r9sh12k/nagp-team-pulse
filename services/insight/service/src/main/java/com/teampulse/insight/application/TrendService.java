package com.teampulse.insight.application;

import com.teampulse.insight.application.port.InsightReadModel;
import com.teampulse.insight.application.port.InsightReadModel.ChildNode;
import com.teampulse.insight.application.port.InsightReadModel.PersonalDay;
import com.teampulse.insight.application.port.InsightReadModel.TeamGoalMeta;
import com.teampulse.insight.domain.KAnonymity;
import com.teampulse.insight.domain.KAnonymity.Cell;
import com.teampulse.insight.domain.KAnonymity.ShownCell;
import com.teampulse.insight.infrastructure.table.Granularity;
import com.teampulse.insight.infrastructure.table.InsightKeys;
import com.teampulse.security.AuthorizationEvaluator;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.Permission;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.filter.DateRange;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Trend reads (P5.2, P5.3, case-study step ⑦): personal trends for the owner, and aggregated node
 * trends for TEAM_LEAD/MANAGER/WELLNESS_ADMIN inside their grants — never another person's rows (P5).
 * Nodes outside the caller's grants answer 404, so their existence is not revealed.
 */
@Service
public class TrendService {

    private final InsightReadModel readModel;
    private final AuthorizationEvaluator authz;
    private final InsightProperties properties;

    public TrendService(InsightReadModel readModel, AuthorizationEvaluator authz, InsightProperties properties) {
        this.readModel = readModel;
        this.authz = authz;
        this.properties = properties;
    }

    /** The caller's own trend, aggregated per period; includes sensitive types (owner-only). */
    public List<PersonalPoint> personalTrend(DateRange range, String activityType, String granularity) {
        TeamPulsePrincipal me = CurrentUser.require();
        Granularity g = parse(granularity);
        DateRange bounded = range.boundedOrDefault(LocalDate.now(me.timezone()), properties.defaultDays());

        Map<String, PersonalPoint> byPeriod = new TreeMap<>();
        for (String period : g.labelsBetween(bounded.from(), bounded.to())) {
            byPeriod.put(period, new PersonalPoint(period, BigDecimal.ZERO, 0));
        }
        for (PersonalDay day : readModel.personalDays(me.employeeId(), bounded.from(), bounded.to())) {
            if (activityType == null || activityType.equals(day.activityType())) {
                byPeriod.computeIfPresent(g.label(day.day()), (k, p) -> p.plus(day.sum(), day.events()));
            }
        }
        return List.copyOf(byPeriod.values());
    }

    /** Aggregated node trend with k-anonymity per point. */
    public List<ShownCell> nodeTrend(UUID nodeId, DateRange range, String activityType, String granularity) {
        authz.requireOrNotFound(Permission.INSIGHT_VIEW_AGGREGATES, nodeId);
        Granularity g = parse(granularity);
        DateRange bounded = range.boundedOrDefault(LocalDate.now(CurrentUser.require().timezone()), properties.defaultDays());
        String type = activityType == null ? InsightKeys.ALL_TYPES : activityType;

        List<String> periods = g.labelsBetween(bounded.from(), bounded.to());
        Map<String, Cell> cells = readModel.nodeCells(nodeId, g, periods, type);
        List<ShownCell> points = new ArrayList<>(periods.size());
        for (String period : periods) {
            points.add(KAnonymity.single(cells.getOrDefault(period, Cell.empty(period)), properties.kThreshold()));
        }
        return points;
    }

    /**
     * Breakdown of a node into its children for one period, with complementary suppression. The node
     * must be inside the caller's grants; children are part of the same subtree.
     */
    public List<ChildBreakdown> children(UUID nodeId, String period, String activityType, String granularity) {
        authz.requireOrNotFound(Permission.INSIGHT_VIEW_AGGREGATES, nodeId);
        Granularity g = parse(granularity);
        if (period == null || period.isBlank()) {
            throw new InvalidRequestException("period", "period is required, e.g. 2026-11 for MONTH");
        }
        if (!g.isLabel(period)) {
            throw new InvalidRequestException("period", "period " + period + " is not a " + g.name().toLowerCase(Locale.ROOT)
                    + " (expected e.g. " + g.label(LocalDate.of(2026, 11, 28)) + ")");
        }
        String type = activityType == null ? InsightKeys.ALL_TYPES : activityType;
        List<ChildNode> children = readModel.children(nodeId);

        List<Cell> cells = new ArrayList<>(children.size());
        for (ChildNode child : children) {
            Cell cell = readModel.nodeCells(child.nodeId(), g, List.of(period), type).get(period);
            cells.add(cell == null ? Cell.empty(child.nodeId().toString())
                    : new Cell(child.nodeId().toString(), cell.sum(), cell.events(), cell.participants()));
        }
        List<ShownCell> shown = KAnonymity.breakdown(cells, properties.kThreshold());
        List<ChildBreakdown> result = new ArrayList<>(children.size());
        for (int i = 0; i < children.size(); i++) {
            result.add(new ChildBreakdown(children.get(i).nodeId(), children.get(i).name(), shown.get(i)));
        }
        return result;
    }

    /**
     * Team-goal progress for the progress widget: visible to employees homed under the goal's node and to
     * insight viewers of that node; k-anonymous like every shared figure.
     */
    public TeamGoalProgress teamGoalProgress(UUID goalId, LocalDate date) {
        TeamPulsePrincipal me = CurrentUser.require();
        TeamGoalMeta goal = readModel.teamGoal(goalId)
                .filter(g -> me.isHomedUnder(g.nodePath())
                        || me.hasPermissionOn(Permission.INSIGHT_VIEW_AGGREGATES, g.nodePath()))
                .orElseThrow(() -> ResourceNotFoundException.of("TeamGoal", goalId));
        LocalDate day = date != null ? date : LocalDate.now(me.timezone());
        ShownCell cell = KAnonymity.single(readModel.teamGoalDay(goalId, day).orElse(Cell.empty(day.toString())),
                properties.kThreshold());
        Integer percent = cell.suppressed() || goal.targetValue() == null || goal.targetValue().signum() == 0 ? null
                : cell.sum().multiply(BigDecimal.valueOf(100)).divide(goal.targetValue(), 0, RoundingMode.DOWN).intValue();
        return new TeamGoalProgress(goalId, day, goal.targetValue(), cell, percent);
    }

    private static Granularity parse(String granularity) {
        if (granularity == null || granularity.isBlank()) {
            return Granularity.DAY;
        }
        try {
            return Granularity.valueOf(granularity.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new InvalidRequestException("granularity", "granularity must be day, week or month");
        }
    }

    public record PersonalPoint(String period, BigDecimal sum, long events) {
        PersonalPoint plus(BigDecimal moreSum, long moreEvents) {
            return new PersonalPoint(period, sum.add(moreSum), events + moreEvents);
        }
    }

    public record ChildBreakdown(UUID nodeId, String name, ShownCell value) {
    }

    /** @param percent towards the goal target; {@code null} when suppressed */
    public record TeamGoalProgress(UUID goalId, LocalDate date, BigDecimal target, ShownCell value, Integer percent) {
    }
}
