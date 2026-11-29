package com.teampulse.insight.aggregator;

import com.teampulse.insight.aggregator.RollupPlan.Target;
import com.teampulse.insight.infrastructure.table.Granularity;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** P5.1: rollups at all four levels, and sensitive types never reach shared items (rule P4). */
class RollupPlanTest {

    private final UUID org = UUID.randomUUID(), bu = UUID.randomUUID(), acc = UUID.randomUUID(), prj = UUID.randomUUID();
    private final String path = "/" + org + "/" + bu + "/" + acc + "/" + prj;
    private final LocalDate day = LocalDate.of(2026, 11, 25);

    @Test
    void contributesToEveryAncestorGranularityAndToTheAllTypeRollup() {
        List<Target> targets = RollupPlan.targets(path, false, "STEPS", day);

        assertThat(targets).hasSize(4 * 3 * 2);
        assertThat(targets).extracting(Target::nodeId).containsOnly(org, bu, acc, prj);
        assertThat(targets).contains(
                new Target(prj, Granularity.DAY, "2026-11-25", "STEPS"),
                new Target(org, Granularity.WEEK, "2026-W48", "ALL"),
                new Target(bu, Granularity.MONTH, "2026-11", "STEPS"));
    }

    @Test
    void sensitiveActivitiesAndHomelessEmployeesNeverReachSharedRollups() {
        assertThat(RollupPlan.targets(path, true, "SLEEP", day)).isEmpty();
        assertThat(RollupPlan.targets(null, false, "STEPS", day)).isEmpty();
    }

    @Test
    void participantMarkersArePseudonymousAndStable() {
        ParticipantHasher hasher = new ParticipantHasher("a-test-key-that-is-long-enough-123456");
        UUID employee = UUID.randomUUID();

        assertThat(hasher.hash(employee)).isEqualTo(hasher.hash(employee)).doesNotContain(employee.toString());
        assertThat(hasher.hash(employee)).isNotEqualTo(hasher.hash(UUID.randomUUID()));
    }
}
