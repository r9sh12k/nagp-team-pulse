package com.teampulse.insight.application.port;

import com.teampulse.insight.domain.KAnonymity.Cell;
import com.teampulse.insight.infrastructure.table.Granularity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Port to {@code tp-insights}, written by the insight-aggregator Lambda (same bounded context). */
public interface InsightReadModel {

    /** Personal daily items of the employee (owner-only data, may include sensitive types). */
    List<PersonalDay> personalDays(UUID employeeId, LocalDate from, LocalDate to);

    /** Rollup cells of a node for the given periods; periods without data are absent. */
    Map<String, Cell> nodeCells(UUID nodeId, Granularity granularity, List<String> periods, String type);

    /** Active children of a node (for breakdowns). */
    List<ChildNode> children(UUID nodeId);

    Optional<TeamGoalMeta> teamGoal(UUID goalId);

    Optional<Cell> teamGoalDay(UUID goalId, LocalDate day);

    /** Every known organization (for the reconciliation job). */
    List<UUID> organizations();

    record PersonalDay(LocalDate day, String activityType, BigDecimal sum, long events) {
    }

    record ChildNode(UUID nodeId, String name) {
    }

    record TeamGoalMeta(UUID goalId, String nodePath, String activityType, BigDecimal targetValue) {
    }
}
