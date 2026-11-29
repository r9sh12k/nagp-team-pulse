package com.teampulse.tools.router;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reads the real routing.yaml from the sibling infra repository when present, so a broken routing file
 * fails this build too.
 */
class RoutingTest {

    private static final Path INFRA_ROUTING = Path.of("../../../teampulse-infra/events/routing.yaml");

    @Test
    void loadsTheSharedRoutingFile() throws Exception {
        if (!Files.exists(INFRA_ROUTING)) {
            return; // infra repository not checked out next to the workspace
        }
        Routing routing = Routing.load(INFRA_ROUTING);

        assertThat(routing.subscribersOf("ActivityCompleted.v1")).extracting(Routing.Consumer::name)
                .contains("streak-calculator", "challenge-progress", "badge-evaluator", "insight-aggregator",
                        "notification-service");
        assertThat(routing.consumers().get("streak-calculator").isLambda()).isTrue();
        assertThat(routing.schedules()).containsKeys("reminder-tick", "challenge-close-out");
    }

    @Test
    void rejectsSchedulesWithUnknownTargets(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path file = dir.resolve("routing.yaml");
        Files.writeString(file, """
                consumers:
                  a: { kind: service, events: [X.v1] }
                schedules:
                  t: { expression: rate(1 hour), detailType: T.v1, target: missing }
                """);

        assertThatThrownBy(() -> Routing.load(file)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void parsesRateExpressions() {
        assertThat(LocalEventRouter.parseRate("rate(15 minutes)")).isEqualTo(Duration.ofMinutes(15));
        assertThat(LocalEventRouter.parseRate("rate(1 hour)")).isEqualTo(Duration.ofHours(1));
    }
}
