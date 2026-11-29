package com.teampulse.insight;

import com.teampulse.insight.application.InsightProperties;
import com.teampulse.insight.application.ReconciliationJob;
import com.teampulse.insight.application.port.InsightReadModel;
import com.teampulse.insight.application.port.TrackingReports;
import com.teampulse.insight.infrastructure.table.Granularity;
import com.teampulse.insight.domain.KAnonymity.Cell;
import com.teampulse.security.NodeDirectory;
import com.teampulse.test.TestJwts;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * insight-service through its HTTP API: personal trends, k-anonymous node trends and breakdowns, team-goal
 * progress, and the daily reconciliation. DynamoDB and event-tracking are replaced by in-memory fakes of their
 * ports (insight-service has no database of its own, so this test needs no Docker).
 */
@SpringBootTest(properties = {
        "spring.cloud.aws.region.static=eu-west-1",
        // insight-service owns no database; tp-test-support puts JDBC/JPA on the test classpath only
        "spring.autoconfigure.exclude="
                + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.jdbc.autoconfigure.DataSourceInitializationAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration,"
                + "com.teampulse.persistence.TeamPulsePersistenceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(InsightApiIntegrationTest.Fakes.class)
class InsightApiIntegrationTest {

    static {
        System.setProperty("aws.region", "eu-west-1"); // the DynamoDB client is built but never called
    }

    static final UUID ORG = UUID.randomUUID();
    static final UUID TEAM_BIG = UUID.randomUUID();
    static final UUID TEAM_SMALL = UUID.randomUUID();
    static final UUID GOAL = UUID.randomUUID();
    static final String ORG_PATH = "/" + ORG;
    static final Map<UUID, Long> PARTICIPANTS = Map.of(ORG, 9L, TEAM_BIG, 7L, TEAM_SMALL, 2L);
    static final Map<String, Long> REPORTED = new ConcurrentHashMap<>();
    static volatile boolean reportsFail;

    /** One fake for both read-side ports: the DynamoDB read model is also the node directory. */
    static class FakeReadModel implements InsightReadModel, NodeDirectory {
        @Override
        public List<PersonalDay> personalDays(UUID employeeId, LocalDate from, LocalDate to) {
            return List.of(new PersonalDay(to, "STEPS", new BigDecimal("6000"), 1),
                    new PersonalDay(to, "WATER", new BigDecimal("1500"), 2),
                    new PersonalDay(from.minusDays(1), "STEPS", BigDecimal.TEN, 1)); // outside the range: ignored
        }

        @Override
        public Map<String, Cell> nodeCells(UUID nodeId, Granularity granularity, List<String> periods, String type) {
            Map<String, Cell> cells = new HashMap<>();
            long people = PARTICIPANTS.getOrDefault(nodeId, 0L);
            // the newest period has no data: an empty cell is suppressed too
            periods.stream().limit(Math.max(0, periods.size() - 1))
                    .forEach(p -> cells.put(p, new Cell(p, new BigDecimal(people * 1000), people * 3, people)));
            if (periods.size() == 1) {
                cells.put(periods.getFirst(), new Cell(periods.getFirst(), new BigDecimal(people * 1000), people * 3, people));
            }
            return cells;
        }

        @Override
        public List<ChildNode> children(UUID nodeId) {
            return nodeId.equals(ORG) ? List.of(new ChildNode(TEAM_BIG, "Phoenix"), new ChildNode(TEAM_SMALL, "Orion"),
                    new ChildNode(UUID.randomUUID(), "Empty")) : List.of();
        }

        @Override
        public Optional<TeamGoalMeta> teamGoal(UUID goalId) {
            return goalId.equals(GOAL)
                    ? Optional.of(new TeamGoalMeta(GOAL, ORG_PATH + "/" + TEAM_BIG, "STEPS", new BigDecimal("10000")))
                    : Optional.empty();
        }

        @Override
        public Optional<Cell> teamGoalDay(UUID goalId, LocalDate day) {
            return Optional.of(new Cell(day.toString(), new BigDecimal("4250"), 12, 6));
        }

        @Override
        public List<UUID> organizations() {
            return List.of(ORG, UUID.randomUUID());
        }

        @Override
        public Optional<String> currentPath(UUID nodeId) {
            if (nodeId.equals(ORG)) {
                return Optional.of(ORG_PATH);
            }
            return PARTICIPANTS.containsKey(nodeId) ? Optional.of(ORG_PATH + "/" + nodeId) : Optional.empty();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        @Bean
        @Primary
        FakeReadModel fakeReadModel() {
            return new FakeReadModel();
        }

        @Bean
        @Primary
        TrackingReports fakeTrackingReports() {
            return (orgId, day) -> {
                if (reportsFail && !orgId.equals(ORG)) {
                    throw new IllegalStateException("event-tracking unavailable");
                }
                return orgId.equals(ORG)
                        ? List.of(new TrackingReports.PathCount(ORG_PATH + "/" + TEAM_BIG, 21),
                        new TrackingReports.PathCount(ORG_PATH + "/" + TEAM_SMALL, 10))
                        : List.of();
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ReconciliationJob reconciliation;
    @Autowired MeterRegistry meters;

    private TestJwts manager;

    @BeforeEach
    void managerOfTheWholeOrganisation() {
        manager = TestJwts.employee(ORG, ORG_PATH + "/" + TEAM_BIG).grant("MANAGER:" + ORG_PATH);
    }

    @Test
    void employeesSeeTheirOwnTrendPerDayWeekOrMonth() throws Exception {
        TestJwts me = TestJwts.employee(ORG, ORG_PATH + "/" + TEAM_BIG);
        mvc.perform(get("/api/v1/me/insights/trends").with(me.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(30)); // default window: 30 days
        String today = LocalDate.now(me.principal().timezone()).toString();
        mvc.perform(get("/api/v1/me/insights/trends").with(me.build()).param("activityType", "STEPS")
                        .param("from", LocalDate.parse(today).minusDays(6).toString()).param("to", today))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[6].sum").value(6000))
                .andExpect(jsonPath("$[6].events").value(1));
        mvc.perform(get("/api/v1/me/insights/trends").with(me.build()).param("granularity", "week"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/me/insights/trends").with(me.build()).param("granularity", "month"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/me/insights/trends").with(me.build()).param("granularity", "year"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void nodeTrendsAreKAnonymousAndScoped() throws Exception {
        mvc.perform(get("/api/v1/insights/nodes/" + TEAM_BIG + "/trends").with(manager.build())
                        .param("from", LocalDate.now().minusDays(2).toString()).param("to", LocalDate.now().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].suppressed").value(false))
                .andExpect(jsonPath("$[0].participants").value(7))
                .andExpect(jsonPath("$[2].suppressed").value(true));
        mvc.perform(get("/api/v1/insights/nodes/" + TEAM_SMALL + "/trends").with(manager.build()).param("activityType", "STEPS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].suppressed").value(true))
                .andExpect(jsonPath("$[0].sum").doesNotExist());
        // An employee without an insight role, and a node outside the grant: 404, existence not revealed
        mvc.perform(get("/api/v1/insights/nodes/" + TEAM_BIG + "/trends")
                        .with(TestJwts.employee(ORG, ORG_PATH + "/" + TEAM_BIG).build()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/insights/nodes/" + UUID.randomUUID() + "/trends").with(manager.build()))
                .andExpect(status().isNotFound());
    }

    @Test
    void childBreakdownsUseComplementarySuppression() throws Exception {
        String month = LocalDate.now().toString().substring(0, 7);
        mvc.perform(get("/api/v1/insights/nodes/" + ORG + "/children").with(manager.build()).param("period", month))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[1].value.suppressed").value(true));
        mvc.perform(get("/api/v1/insights/nodes/" + ORG + "/children").with(manager.build())
                        .param("period", LocalDate.now().toString()).param("granularity", "day").param("activityType", "STEPS"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/insights/nodes/" + ORG + "/children").with(manager.build()).param("period", "2026-13-99"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/insights/nodes/" + ORG + "/children").with(manager.build()).param("period", " "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void teamGoalProgressIsVisibleToTheTeamAndItsViewers() throws Exception {
        mvc.perform(get("/api/v1/insights/team-goals/" + GOAL + "/progress")
                        .with(TestJwts.employee(ORG, ORG_PATH + "/" + TEAM_BIG).build()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.percent").value(42));
        mvc.perform(get("/api/v1/insights/team-goals/" + GOAL + "/progress").with(manager.build())
                        .param("date", LocalDate.now().minusDays(1).toString()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/insights/team-goals/" + GOAL + "/progress")
                        .with(TestJwts.employee(ORG, ORG_PATH + "/" + TEAM_SMALL).build()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/insights/team-goals/" + UUID.randomUUID() + "/progress").with(manager.build()))
                .andExpect(status().isNotFound());
    }

    @Test
    void reconciliationReportsTheDriftAndSurvivesAnOrganisationFailing() {
        reportsFail = true;
        reconciliation.reconcile();
        reportsFail = false;
        reconciliation.reconcile();
        // expected 31 events (event-tracking); found 21 + 6 in the read model
        assertThat(meters.get("insight_reconciliation_drift_pct").gauge().value()).isGreaterThan(0.0);
    }

    @Test
    void theKThresholdHasSafeDefaultsAndBounds() {
        InsightProperties defaults = new InsightProperties(0, 0);
        assertThat(defaults.kThreshold()).isEqualTo(5);
        assertThat(defaults.defaultDays()).isEqualTo(30);
        assertThatThrownBy(() -> new InsightProperties(1, 30)).isInstanceOf(IllegalArgumentException.class);
    }
}
