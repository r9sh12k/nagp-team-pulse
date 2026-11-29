package com.teampulse.tracking;

import com.jayway.jsonpath.JsonPath;
import com.teampulse.events.HabitEvents.ActivityTypeChanged;
import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.events.HabitEvents.TeamGoalSnapshot;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.test.PostgresTestcontainersConfiguration;
import com.teampulse.test.TestJwts;
import com.teampulse.tracking.application.ProjectionService;
import com.teampulse.tracking.application.TrackingErasureService;
import com.teampulse.tracking.application.port.HabitLookup;
import com.teampulse.tracking.application.port.StreakReader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * event-tracking-service end to end against PostgreSQL 18: logging activities (idempotency, validation, privacy),
 * history, retraction, progress, the internal report and the event projections. habit-service and DynamoDB are
 * replaced by in-memory fakes of their ports. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.liquibase.enabled=true",
        "spring.cloud.aws.region.static=eu-west-1",
        "teampulse.events.outbox.poll-interval=1h"
})
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, TrackingApiIntegrationTest.Fakes.class})
@Testcontainers(disabledWithoutDocker = true)
class TrackingApiIntegrationTest {

    static final Map<UUID, HabitSnapshot> REMOTE_HABITS = new ConcurrentHashMap<>();

    static {
        // The DynamoDB client (never called: its port is faked) reads the region from the AWS SDK chain
        System.setProperty("aws.region", "eu-west-1");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        @Bean
        @Primary
        HabitLookup fakeHabitService() {
            return (habitId, orgId) -> Optional.ofNullable(REMOTE_HABITS.get(habitId));
        }

        @Bean
        @Primary
        StreakReader fakeStreaks() {
            return new StreakReader() {
                @Override
                public List<StreakView> streaks(UUID employeeId) {
                    return List.of(new StreakView(UUID.randomUUID(), 3, 7, "DAILY", LocalDate.now().toString()));
                }

                @Override
                public Map<HabitDay, BigDecimal> dayTotals(UUID employeeId, List<HabitDay> keys) {
                    Map<HabitDay, BigDecimal> totals = new HashMap<>();
                    keys.forEach(k -> totals.put(k, new BigDecimal("4000")));
                    return totals;
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired ProjectionService projections;
    @Autowired TrackingErasureService erasure;

    private UUID orgId;
    private String teamPath;
    private TestJwts me;
    private UUID habitId;
    private UUID goalId;

    @BeforeEach
    void projectionsFromHabitService() {
        orgId = UUID.randomUUID();
        teamPath = "/" + orgId + "/" + UUID.randomUUID();
        me = TestJwts.employee(orgId, teamPath).timezone("UTC");
        habitId = UUID.randomUUID();
        goalId = UUID.randomUUID();
        inTenant(() -> {
            projections.applyActivityType(type("STEPS", "STEPS", true));
            projections.applyActivityType(type("WATER", "ML", true));
            projections.applyActivityType(type("WATER", "ML", true)); // an update of an existing entry
            projections.applyActivityType(type("ROWING", "MINUTES", false));
            projections.applyHabit(habit(habitId, me.employeeId(), "STEPS", "ACTIVE", 1));
            projections.applyTeamGoal(goal(goalId, teamPath, "STEPS", LocalDate.now().minusDays(1), null, 1));
        });
    }

    @Test
    void anActivityIsLoggedExactlyOncePerIdempotencyKey() throws Exception {
        String body = activity("habitId", habitId, "STEPS", "6000", "STEPS", Instant.now().minus(1, ChronoUnit.HOURS));

        mvc.perform(post("/api/v1/activities").with(me.build()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired());
        String first = log(me, "key-1", body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String replay = log(me, "key-1", body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(replay, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        log(me, "key-1", body.replace("6000", "7000")).andExpect(status().is(422));

        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE event_type = 'ActivityCompleted.v1'")
                .query(Long.class).single()).isPositive();
    }

    @Test
    void invalidActivitiesAreRejected() throws Exception {
        Instant hourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
        // exactly one target
        log(me, "k1", "{\"activityType\":\"STEPS\",\"quantity\":10,\"unit\":\"STEPS\",\"occurredAt\":\"" + hourAgo + "\"}")
                .andExpect(status().isBadRequest());
        log(me, "k2", activity("habitId", habitId, "CYCLING", "10", "KM", hourAgo)).andExpect(status().isBadRequest());
        log(me, "k3", activity("habitId", habitId, "STEPS", "10", "ML", hourAgo)).andExpect(status().isBadRequest());
        log(me, "k4", activity("habitId", habitId, "ROWING", "10", "MINUTES", hourAgo)).andExpect(status().isBadRequest());
        log(me, "k5", activity("habitId", habitId, "WATER", "10", "ML", hourAgo)).andExpect(status().isBadRequest());
        log(me, "k6", activity("habitId", habitId, "STEPS", "10", "STEPS", Instant.now().plus(2, ChronoUnit.DAYS)))
                .andExpect(status().isBadRequest());
        log(me, "k7", activity("habitId", habitId, "STEPS", "999999", "STEPS", hourAgo)).andExpect(status().isBadRequest());
        // someone else's habit, and an unknown one, answer 404 (rule P1)
        log(TestJwts.employee(orgId, teamPath), "k8", activity("habitId", habitId, "STEPS", "10", "STEPS", hourAgo))
                .andExpect(status().isNotFound());
        log(me, "k9", activity("habitId", UUID.randomUUID(), "STEPS", "10", "STEPS", hourAgo))
                .andExpect(status().isNotFound());
        // an archived habit cannot take activities
        inTenant(() -> projections.applyHabit(habit(habitId, me.employeeId(), "STEPS", "ARCHIVED", 2)));
        inTenant(() -> projections.applyHabit(habit(habitId, me.employeeId(), "STEPS", "ACTIVE", 1))); // stale: ignored
        log(me, "k10", activity("habitId", habitId, "STEPS", "10", "STEPS", hourAgo)).andExpect(status().isConflict());
    }

    @Test
    void everyOrganisationHasItsOwnActivityCatalog() throws Exception {
        // Regression: catalog rows took their id from the code alone, so a second organisation's STEPS collided
        // with the first one's on the primary key and its catalog never arrived (no one there could log activity).
        UUID otherOrg = UUID.randomUUID();
        String otherTeam = "/" + otherOrg + "/" + UUID.randomUUID();
        TestJwts other = TestJwts.employee(otherOrg, otherTeam).timezone("UTC");
        UUID otherHabit = UUID.randomUUID();
        TenantContext.runInTenant(otherOrg, () -> new TransactionTemplate(txManager).executeWithoutResult(s -> {
            projections.applyActivityType(type("STEPS", "STEPS", true));
            projections.applyHabit(habit(otherHabit, other.employeeId(), "STEPS", "ACTIVE", 1));
        }));

        assertThat(jdbc.sql("SELECT count(*) FROM activity_type_ref WHERE code = 'STEPS' AND org_id IN (:a, :b)")
                .param("a", orgId).param("b", otherOrg).query(Long.class).single()).isEqualTo(2);
        log(other, "other-org", activity("habitId", otherHabit, "STEPS", "1000", "STEPS",
                Instant.now().minus(1, ChronoUnit.HOURS))).andExpect(status().isCreated());
    }

    @Test
    void aHabitNotYetProjectedIsFetchedFromHabitService() throws Exception {
        UUID fresh = UUID.randomUUID();
        REMOTE_HABITS.put(fresh, habit(fresh, me.employeeId(), "WATER", "ACTIVE", 1));
        log(me, "fresh", activity("habitId", fresh, "WATER", "500", "ML", Instant.now().minus(5, ChronoUnit.MINUTES)))
                .andExpect(status().isCreated());
        assertThat(jdbc.sql("SELECT count(*) FROM habit_ref WHERE id = :id").param("id", fresh)
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void teamGoalActivitiesFollowTheGoalsRules() throws Exception {
        Instant hourAgo = Instant.now().minus(1, ChronoUnit.HOURS);
        log(me, "g1", activity("teamGoalId", goalId, "STEPS", "3000", "STEPS", hourAgo)).andExpect(status().isCreated());
        log(me, "g2", activity("teamGoalId", goalId, "WATER", "100", "ML", hourAgo)).andExpect(status().isBadRequest());
        log(TestJwts.employee(orgId, "/" + orgId + "/elsewhere"), "g3",
                activity("teamGoalId", goalId, "STEPS", "10", "STEPS", hourAgo)).andExpect(status().isNotFound());

        UUID closed = UUID.randomUUID();
        inTenant(() -> projections.applyTeamGoal(goal(closed, teamPath, "STEPS", LocalDate.now().minusDays(10),
                LocalDate.now().minusDays(5), 1)));
        log(me, "g4", activity("teamGoalId", closed, "STEPS", "10", "STEPS", hourAgo)).andExpect(status().isBadRequest());
        inTenant(() -> projections.applyTeamGoal(goal(closed, teamPath, "STEPS", LocalDate.now().minusDays(10), null, 2)));
        log(me, "g5", activity("teamGoalId", closed, "STEPS", "10", "STEPS", hourAgo)).andExpect(status().isCreated());
    }

    @Test
    void historyRetractionProgressAndReports() throws Exception {
        String id = JsonPath.read(log(me, "h1", activity("habitId", habitId, "STEPS", "5000", "STEPS",
                Instant.now().minus(2, ChronoUnit.HOURS))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(get("/api/v1/me/activities").with(me.build()).param("activityType", "STEPS")
                        .param("from", LocalDate.now().minusDays(1).toString()).param("to", LocalDate.now().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/v1/me/progress").with(me.build())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].habitId").value(habitId.toString()));
        mvc.perform(get("/api/v1/me/progress").with(me.build()).param("date", LocalDate.now().minusDays(3).toString()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/me/streaks").with(me.build())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].current").value(3));

        mvc.perform(get("/internal/v1/reports/daily-counts").header("X-Org-Id", orgId).param("date", LocalDate.now().toString())
                        .with(TestJwts.serviceClient("insight-service", "internal:tracking.read")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].events").value(1));

        mvc.perform(delete("/api/v1/activities/" + id).with(TestJwts.employee(orgId, teamPath).build()))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/activities/" + id).with(me.build())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/activities/" + id).with(me.build())).andExpect(status().isNoContent()); // no-op
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE event_type = 'ActivityRetracted.v1' AND aggregate_id = :id")
                .param("id", UUID.fromString(id)).query(Long.class).single()).isEqualTo(1);

        // EmployeeOffboarded → the leaver's activities and habit projections are erased
        inTenant(() -> erasure.erase(me.employeeId()));
        assertThat(jdbc.sql("SELECT count(*) FROM activity_event WHERE employee_id = :e").param("e", me.employeeId())
                .query(Long.class).single()).isZero();
    }

    private ResultActions log(TestJwts who, String key, String body) throws Exception {
        return mvc.perform(post("/api/v1/activities").with(who.build()).header("Idempotency-Key", "test-key-" + key) // 8-100 chars
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String activity(String targetField, UUID target, String type, String quantity, String unit,
                                   Instant occurredAt) {
        return "{\"%s\":\"%s\",\"activityType\":\"%s\",\"quantity\":%s,\"unit\":\"%s\",\"occurredAt\":\"%s\"}"
                .formatted(targetField, target, type, quantity, unit, occurredAt);
    }

    private static ActivityTypeChanged type(String code, String unit, boolean active) {
        return new ActivityTypeChanged(code, code, unit, false, new BigDecimal("50000"), new BigDecimal("100000"), active);
    }

    private static HabitSnapshot habit(UUID id, UUID owner, String type, String status, long version) {
        String unit = type.equals("WATER") ? "ML" : "STEPS";
        return new HabitSnapshot(id, owner, type, unit, new BigDecimal("8000"), "DAILY", null, "UTC", status, version);
    }

    private static TeamGoalSnapshot goal(UUID id, String path, String type, LocalDate start, LocalDate end, long version) {
        return new TeamGoalSnapshot(id, UUID.randomUUID(), path, "Goal", type, "STEPS", new BigDecimal("250000"), "WEEKLY",
                start, end, "ACTIVE", version);
    }

    private void inTenant(Runnable work) {
        TenantContext.runInTenant(orgId, () -> new TransactionTemplate(txManager).executeWithoutResult(s -> work.run()));
    }
}
