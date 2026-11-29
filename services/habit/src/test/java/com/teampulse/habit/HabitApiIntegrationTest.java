package com.teampulse.habit;

import com.jayway.jsonpath.JsonPath;
import com.teampulse.habit.application.ActivityTypeService;
import com.teampulse.habit.application.HabitErasureService;
import com.teampulse.habit.application.TeamGoalService;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.test.PostgresTestcontainersConfiguration;
import com.teampulse.test.TestJwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * habit-service end to end against PostgreSQL 18 (Testcontainers): the HTTP API through the application and domain
 * layers, plus the event-driven paths (catalog seeding, archived nodes, erasure). Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.liquibase.enabled=true",
        "spring.cloud.aws.region.static=eu-west-1",
        "teampulse.events.outbox.poll-interval=1h"
})
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class HabitApiIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired ActivityTypeService catalog;
    @Autowired TeamGoalService teamGoals;
    @Autowired HabitErasureService erasure;

    private UUID orgId;
    private UUID teamId;
    private String orgPath;
    private String teamPath;

    @BeforeEach
    void organisationWithOneTeamAndTheDefaultCatalog() {
        orgId = UUID.randomUUID();
        teamId = UUID.randomUUID();
        orgPath = "/" + orgId;
        teamPath = orgPath + "/" + teamId;
        nodeRef(orgId, "ORG", "Org", orgPath);
        nodeRef(teamId, "PROJECT", "Phoenix", teamPath);
        inTenant(() -> catalog.seedDefaults());
    }

    @Test
    void anEmployeeManagesTheirOwnHabits() throws Exception {
        TestJwts me = TestJwts.employee(orgId, teamPath);

        MvcResult created = mvc.perform(post("/api/v1/habits").with(me.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Daily walk","activityType":"STEPS","targetValue":8000,"period":"DAILY",
                                 "scheduleDays":["MONDAY","WEDNESDAY"],"reminderTime":"08:30"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unit").value("STEPS"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        String etag = created.getResponse().getHeader("ETag");

        mvc.perform(get("/api/v1/habits/" + id).with(me.build())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/habits").with(me.build())
                        .param("activityType", "STEPS").param("status", "ACTIVE").param("q", "walk")
                        .param("from", LocalDate.now().minusDays(1).toString()).param("to", LocalDate.now().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/v1/habits").with(me.build()).param("q", "no-such-habit"))
                .andExpect(jsonPath("$.items.length()").value(0));

        String pause = """
                {"name":"Daily walk","targetValue":9000,"period":"DAILY","status":"PAUSED"}""";
        mvc.perform(patch("/api/v1/habits/" + id).with(me.build()).contentType(MediaType.APPLICATION_JSON).content(pause))
                .andExpect(status().isPreconditionRequired());
        MvcResult paused = mvc.perform(patch("/api/v1/habits/" + id).with(me.build()).header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(pause))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"))
                .andExpect(jsonPath("$.targetValue").value(9000))
                .andReturn();
        mvc.perform(patch("/api/v1/habits/" + id).with(me.build()).header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON).content(pause))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(patch("/api/v1/habits/" + id).with(me.build()).header("If-Match", paused.getResponse().getHeader("ETag"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Daily walk\",\"targetValue\":9000,\"period\":\"WEEKLY\",\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Rule P1: nobody else can address the habit
        mvc.perform(get("/api/v1/habits/" + id).with(TestJwts.employee(orgId, teamPath).build()))
                .andExpect(status().isNotFound());

        mvc.perform(delete("/api/v1/habits/" + id).with(me.build())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/habits/" + id).with(me.build())).andExpect(jsonPath("$.status").value("ARCHIVED"));

        mvc.perform(get("/internal/v1/habits/" + id).header("X-Org-Id", orgId)
                        .with(TestJwts.serviceClient("event-tracking-service", "internal:habit.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value(me.employeeId().toString()));
        mvc.perform(get("/internal/v1/habits/" + UUID.randomUUID()).header("X-Org-Id", orgId)
                        .with(TestJwts.serviceClient("event-tracking-service", "internal:habit.read")))
                .andExpect(status().isNotFound());
    }

    @Test
    void habitsNeedAKnownActivityType() throws Exception {
        mvc.perform(post("/api/v1/habits").with(TestJwts.employee(orgId, teamPath).build())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Swim\",\"activityType\":\"SWIMMING\",\"targetValue\":30,\"period\":\"DAILY\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void wellnessAdminsMaintainTheCatalog() throws Exception {
        TestJwts admin = TestJwts.employee(orgId, orgPath).grant("WELLNESS_ADMIN:" + orgPath);
        String yoga = """
                {"name":"Yoga","unit":"MINUTES","maxPerEvent":120,"maxPerDay":240,"sensitive":false,"active":true}""";

        mvc.perform(put("/api/v1/activity-types/YOGA").with(TestJwts.employee(orgId, teamPath).build())
                        .contentType(MediaType.APPLICATION_JSON).content(yoga))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/activity-types/YOGA").with(admin.build()).contentType(MediaType.APPLICATION_JSON).content(yoga))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("YOGA"));
        mvc.perform(put("/api/v1/activity-types/YOGA").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content(yoga.replace("\"active\":true", "\"active\":false")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/v1/activity-types").with(admin.build()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6));
        mvc.perform(get("/api/v1/activity-types").with(admin.build()).param("includeInactive", "true"))
                .andExpect(jsonPath("$.length()").value(7));
    }

    @Test
    void teamLeadsRunTeamGoalsThatMembersJoin() throws Exception {
        TestJwts lead = TestJwts.employee(orgId, teamPath).grant("TEAM_LEAD:" + teamPath);
        TestJwts member = TestJwts.employee(orgId, teamPath);
        TestJwts outsider = TestJwts.employee(orgId, orgPath + "/" + UUID.randomUUID());
        String goal = """
                {"nodeId":"%s","name":"Phoenix 250k steps","activityType":"STEPS","targetValue":250000,
                 "period":"WEEKLY","startDate":"%s","endDate":"%s"}"""
                .formatted(teamId, LocalDate.now(), LocalDate.now().plusDays(30));

        mvc.perform(post("/api/v1/team-goals").with(member.build()).contentType(MediaType.APPLICATION_JSON).content(goal))
                .andExpect(status().isForbidden());
        MvcResult created = mvc.perform(post("/api/v1/team-goals").with(lead.build())
                        .contentType(MediaType.APPLICATION_JSON).content(goal))
                .andExpect(status().isCreated())
                .andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        mvc.perform(patch("/api/v1/team-goals/" + id).with(lead.build())
                        .header("If-Match", created.getResponse().getHeader("ETag"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Phoenix 300k steps\",\"targetValue\":300000,\"period\":\"WEEKLY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Phoenix 300k steps"));

        mvc.perform(post("/api/v1/team-goals/" + id + "/participants/me").with(member.build()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.joined").value(true));
        mvc.perform(post("/api/v1/team-goals/" + id + "/participants/me").with(member.build()))
                .andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT count(*) FROM team_goal_participant WHERE goal_id = :id")
                .param("id", UUID.fromString(id)).query(Long.class).single()).isEqualTo(1);

        mvc.perform(get("/api/v1/team-goals").with(member.build()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].joined").value(true));
        mvc.perform(get("/api/v1/team-goals").with(lead.build()).param("nodeId", teamId.toString()).param("status", "ACTIVE"))
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/v1/team-goals").with(outsider.build()))
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(post("/api/v1/team-goals/" + id + "/participants/me").with(outsider.build()))
                .andExpect(status().isNotFound());

        mvc.perform(delete("/api/v1/team-goals/" + id + "/participants/me").with(member.build()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/team-goals/" + id).with(member.build())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/team-goals/" + id).with(lead.build())).andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/team-goals/" + id + "/participants/me").with(member.build()))
                .andExpect(status().isNotFound());
    }

    @Test
    void eventsArchiveGoalsOfArchivedNodesAndEraseLeavers() throws Exception {
        TestJwts lead = TestJwts.employee(orgId, teamPath).grant("TEAM_LEAD:" + teamPath);
        TestJwts leaver = TestJwts.employee(orgId, teamPath);
        String goal = """
                {"nodeId":"%s","name":"Water","activityType":"WATER","targetValue":5000,"period":"DAILY","startDate":"%s"}"""
                .formatted(teamId, LocalDate.now());
        String goalId = JsonPath.read(mvc.perform(post("/api/v1/team-goals").with(lead.build())
                        .contentType(MediaType.APPLICATION_JSON).content(goal))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(post("/api/v1/team-goals/" + goalId + "/participants/me").with(leaver.build())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/habits").with(leaver.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hydrate\",\"activityType\":\"WATER\",\"targetValue\":2000,\"period\":\"DAILY\"}"))
                .andExpect(status().isCreated());

        // OrgNodeArchived → the node's active goals close
        int[] archived = new int[1];
        inTenant(() -> archived[0] = teamGoals.archiveForNode(teamId));
        assertThat(archived[0]).isEqualTo(1);

        // EmployeeOffboarded → habits and participations are deleted, and the step is reported
        inTenant(() -> erasure.erase(leaver.employeeId()));
        assertThat(jdbc.sql("SELECT count(*) FROM habit WHERE owner_id = :e").param("e", leaver.employeeId())
                .query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM team_goal_participant WHERE employee_id = :e")
                .param("e", leaver.employeeId()).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE event_type = 'ErasureCompleted.v1'")
                .query(Long.class).single()).isPositive();
    }

    private void nodeRef(UUID id, String type, String name, String path) {
        jdbc.sql("INSERT INTO node_ref (id, org_id, node_type, name, path) VALUES (:id, :org, :type, :name, :path)")
                .param("id", id).param("org", orgId).param("type", type).param("name", name).param("path", path).update();
    }

    private void inTenant(Runnable work) {
        TenantContext.runInTenant(orgId, () -> new TransactionTemplate(txManager).executeWithoutResult(s -> work.run()));
    }
}
