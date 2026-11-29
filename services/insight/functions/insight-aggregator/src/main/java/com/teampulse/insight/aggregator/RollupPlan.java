package com.teampulse.insight.aggregator;

import com.teampulse.events.OrgPaths;
import com.teampulse.insight.infrastructure.table.Granularity;
import com.teampulse.insight.infrastructure.table.InsightKeys;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Which shared rollups one activity contributes to (P5.1): every ancestor in the event's org-path
 * snapshot (Project → Account → BU → Org) × day/week/month × {its type, ALL}. Sensitive activities and
 * employees without a home node contribute to no shared rollup at all (rule P4).
 */
public final class RollupPlan {

    private RollupPlan() {
    }

    /** One rollup cell: node × granularity × period × type. */
    public record Target(UUID nodeId, Granularity granularity, String period, String type) {
    }

    public static List<Target> targets(String orgPath, boolean sensitive, String activityType, LocalDate day) {
        if (sensitive || orgPath == null || orgPath.isBlank()) {
            return List.of();
        }
        List<Target> targets = new ArrayList<>();
        for (UUID node : OrgPaths.nodeIds(orgPath)) {
            for (Granularity g : Granularity.values()) {
                String period = g.label(day);
                targets.add(new Target(node, g, period, activityType));
                targets.add(new Target(node, g, period, InsightKeys.ALL_TYPES));
            }
        }
        return targets;
    }
}
