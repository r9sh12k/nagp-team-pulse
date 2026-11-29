package com.teampulse.challenge;

import com.jayway.jsonpath.JsonPath;
import com.teampulse.challenge.application.ChallengeErasureService;
import com.teampulse.challenge.application.CloseOutService;
import com.teampulse.challenge.application.port.ChallengeReadModel;
import com.teampulse.challenge.domain.TeamLeaderboard.TeamTotals;
import com.teampulse.challenge.infrastructure.persistence.ActivityTypeCatalog;
import com.teampulse.challenge.infrastructure.persistence.ChallengeRepository;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.test.PostgresTestcontainersConfiguration;
import com.teampulse.test.TestJwts;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * challenge-service end to end against PostgreSQL 18: lifecycle and permissions, enrolment (idempotency, aliases,
 * leaving), leaderboards, the hourly close-out, badge rules and the event handlers. The DynamoDB read model
 * written by the Lambdas is replaced by an in-memory fake of its port. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.liquibase.enabled=true",
        "spring.cloud.aws.region.static=eu-west-1",
        "teampulse.events.outbox.poll-interval=1h"
})
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, ChallengeApiIntegrationTest.Fakes.class})
@Testcontainers(disabledWithoutDocker = true)
class ChallengeApiIntegrationTest {

    static {
        System.setProperty("aws.region", "eu-west-1"); // the DynamoDB client is built but never called
    }

    static final Map<UUID, List<TeamTotals>> TEAM_TOTALS = new ConcurrentHashMap<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        @Bean
        @Primary
        ChallengeReadModel fakeReadModel() {
            return new ChallengeReadModel() {
                @Override
                public List<TeamTotals> teamTotals(UUID challengeId) {
                    return TEAM_TOTALS.getOrDefault(challengeId, List.of());
                }

                @Override
                public List<IndividualEntry> topIndividuals(UUID challengeId, int limit) {
                    return List.of(new IndividualEntry("Speedy", new BigDecimal("4200")));
                }

                @Override
                public Optional<BigDecimal> individualPoints(UUID challengeId, UUID employeeId) {
                    return Optional.of(new BigDecimal("4200"));
                }

                @Override
                public List<AwardedBadge> badges(UUID employeeId) {
                    return List.of(new AwardedBadge("FIRST_STEP", "First step", Instant.now()));
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired ActivityTypeCatalog catalog;
    @Autowired ChallengeRepository challengeRepository;
    @Autowired CloseOutService closeOut;
    @Autowired ChallengeErasureService erasure;

    private UUID orgId;
    private UUID buId;
    private UUID teamA;
    private UUID teamB;
    private String buPath;
    private String teamAPath;
    private String teamBPath;
    private TestJwts manager;

    @BeforeEach
    void organisationCatalogAndManager() {
        orgId = UUID.randomUUID();
        buId = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        teamA = UUID.randomUUID();
        teamB = UUID.randomUUID();
        String orgPath = "/" + orgId;
        buPath = orgPath + "/" + buId;
        String accountPath = buPath + "/" + account;
        teamAPath = accountPath + "/" + teamA;
        teamBPath = accountPath + "/" + teamB;
        nodeRef(orgId, "ORG", orgPath);
        nodeRef(buId, "BU", buPath);
        nodeRef(account, "ACCOUNT", accountPath);
        nodeRef(teamA, "PROJECT", teamAPath);
        nodeRef(teamB, "PROJECT", teamBPath);
        inTenant(() -> {
            catalog.upsert(orgId, "STEPS", false, true);
            catalog.upsert(orgId, "SLEEP", true, true);
        });
        manager = TestJwts.employee(orgId, teamAPath).grant("MANAGER:" + buPath);
    }

    @Test
    void managersRunTheLifecycleInsideTheirScope() throws Exception {
        String body = challenge(buId, "December Step-Up", "STEPS", LocalDate.now(), LocalDate.now().plusDays(20));

        mvc.perform(post("/api/v1/challenges").with(TestJwts.employee(orgId, teamAPath).build())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/challenges").with(manager.build()).contentType(MediaType.APPLICATION_JSON)
                        .content(challenge(buId, "Sleepers", "SLEEP", LocalDate.now(), LocalDate.now().plusDays(5))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/challenges").with(manager.build()).contentType(MediaType.APPLICATION_JSON)
                        .content(challenge(buId, "Rowers", "ROWING", LocalDate.now(), LocalDate.now().plusDays(5))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/challenges").with(manager.build()).contentType(MediaType.APPLICATION_JSON)
                        .content(challenge(buId, "Old", "STEPS", LocalDate.now().minusDays(10), LocalDate.now())))
                .andExpect(status().isBadRequest());

        MvcResult created = mvc.perform(post("/api/v1/challenges").with(manager.build())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT")).andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        // drafts are invisible to employees
        mvc.perform(get("/api/v1/challenges/" + id).with(TestJwts.employee(orgId, teamAPath).build()))
                .andExpect(status().isNotFound());
        MvcResult draft = mvc.perform(get("/api/v1/challenges/" + id).with(manager.build()))
                .andExpect(status().isOk()).andReturn();
        mvc.perform(patch("/api/v1/challenges/" + id).with(manager.build())
                        .header("If-Match", draft.getResponse().getHeader("ETag")).contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("December Step-Up", "December Step-Up 2")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("December Step-Up 2"));
        mvc.perform(get("/api/v1/challenges").with(manager.build()).param("view", "managed").param("status", "DRAFT"))
                .andExpect(jsonPath("$.items.length()").value(1));

        mvc.perform(post("/api/v1/challenges/" + id + "/publish").with(manager.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(get("/api/v1/challenges").with(TestJwts.employee(orgId, teamBPath).build())
                        .param("activityType", "STEPS").param("status", "ACTIVE")
                        .param("from", LocalDate.now().toString()).param("to", LocalDate.now().plusDays(30).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/v1/challenges").with(TestJwts.employee(orgId, "/" + orgId + "/" + UUID.randomUUID()).build()))
                .andExpect(jsonPath("$.items.length()").value(0));

        // moved scope: OrgNodeMoved rebases stored paths
        String newBu = "/" + orgId + "/" + UUID.randomUUID();
        inTenant(() -> challengeRepository.rebaseScopePaths(buPath, newBu));
        inTenant(() -> challengeRepository.rebaseScopePaths(newBu, buPath));

        mvc.perform(post("/api/v1/challenges/" + id + "/cancel").with(TestJwts.employee(orgId, teamAPath)
                        .grant("MANAGER:" + teamBPath).build()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/challenges/" + id + "/cancel").with(manager.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(post("/api/v1/challenges/" + id + "/publish").with(manager.build()))
                .andExpect(status().isConflict());
    }

    @Test
    void employeesJoinUnderAnAliasFollowTheBoardsAndLeave() throws Exception {
        String id = activeChallenge(LocalDate.now(), LocalDate.now().plusDays(10));
        TestJwts ana = TestJwts.employee(orgId, teamAPath);
        TestJwts ben = TestJwts.employee(orgId, teamBPath);
        String speedy = "{\"alias\":\"Speedy\",\"leaderboardOptIn\":true}";

        join(ana, id, "join-ana-001", speedy).andExpect(status().isCreated())
                .andExpect(jsonPath("$.teamNodeId").value(teamA.toString()));
        join(ana, id, "join-ana-001", speedy).andExpect(status().isCreated()); // replay
        join(ana, id, "join-ana-002", speedy).andExpect(status().isCreated()); // already joined: same enrolment
        join(ben, id, "join-ben-001", speedy).andExpect(status().isConflict()); // alias taken
        join(ben, id, "join-ben-002", "{\"leaderboardOptIn\":false}").andExpect(status().isCreated());
        join(TestJwts.employee(orgId, "/" + orgId + "/" + UUID.randomUUID()), id, "join-out-001", "{\"leaderboardOptIn\":false}")
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/challenges/" + id + "/enrollments").with(ana.build())
                        .contentType(MediaType.APPLICATION_JSON).content(speedy))
                .andExpect(status().isPreconditionRequired());

        mvc.perform(patch("/api/v1/challenges/" + id + "/enrollments/me").with(ben.build())
                        .contentType(MediaType.APPLICATION_JSON).content(speedy))
                .andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/challenges/" + id + "/enrollments/me").with(ben.build())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"alias\":\"Ben\",\"leaderboardOptIn\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alias").value("Ben"));

        TEAM_TOTALS.put(UUID.fromString(id), List.of(
                new TeamTotals(teamA, new BigDecimal("9000"), 6, 6, Instant.now()),
                new TeamTotals(teamB, new BigDecimal("4000"), 2, 2, Instant.now())));
        mvc.perform(get("/api/v1/challenges/" + id + "/leaderboard").with(ana.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.team.myTeamNodeId").value(teamA.toString()))
                .andExpect(jsonPath("$.team.standings[0].rank").value(1))
                .andExpect(jsonPath("$.team.standings[1].enoughParticipants").value(false));
        mvc.perform(get("/api/v1/challenges/" + id + "/leaderboard").with(ana.build()).param("type", "weekly"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/challenges/" + id + "/leaderboard").with(ana.build()).param("type", "individual"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.individuals[0].alias").value("Speedy"));
        mvc.perform(get("/api/v1/challenges/" + id + "/leaderboard").with(ana.build())
                        .param("type", "individual").param("limit", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/challenges/" + id + "/progress/me").with(ana.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.progressPercent").value(42));
        mvc.perform(get("/api/v1/me/badges").with(ana.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].code").value("FIRST_STEP"));

        mvc.perform(delete("/api/v1/challenges/" + id + "/enrollments/me").with(ana.build())).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/challenges/" + id + "/enrollments/me").with(ana.build())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/challenges/" + id + "/progress/me").with(ana.build())).andExpect(status().isNotFound());

        // EmployeeOffboarded → the leaver's enrolments are erased
        inTenant(() -> erasure.erase(ben.employeeId()));
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE event_type = 'ErasureCompleted.v1'")
                .query(Long.class).single()).isPositive();
    }

    @Test
    void theHourlyTickStartsAndClosesChallenges() throws Exception {
        String ended = activeChallenge(LocalDate.now(), LocalDate.now().plusDays(3));
        String upcoming = createChallenge(LocalDate.now().plusDays(1), LocalDate.now().plusDays(5));
        mvc.perform(post("/api/v1/challenges/" + upcoming + "/publish").with(manager.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        TestJwts ana = TestJwts.employee(orgId, teamAPath);
        join(ana, ended, "join-tick-001", "{\"leaderboardOptIn\":false}").andExpect(status().isCreated());
        TEAM_TOTALS.put(UUID.fromString(ended), List.of(new TeamTotals(teamA, new BigDecimal("50000"), 6, 6, Instant.now())));

        // Move the windows into the past: one challenge ended long ago, the other has started
        jdbc.sql("UPDATE challenge SET start_date = :s, end_date = :e WHERE id = :id")
                .param("s", LocalDate.now(ZoneOffset.UTC).minusDays(10)).param("e", LocalDate.now(ZoneOffset.UTC).minusDays(5))
                .param("id", UUID.fromString(ended)).update();
        jdbc.sql("UPDATE challenge SET start_date = :s WHERE id = :id")
                .param("s", LocalDate.now(ZoneOffset.UTC).minusDays(1)).param("id", UUID.fromString(upcoming)).update();

        closeOut.onTick();
        closeOut.onTick(); // a duplicate tick changes nothing

        mvc.perform(get("/api/v1/challenges/" + ended).with(manager.build())).andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(get("/api/v1/challenges/" + upcoming).with(manager.build())).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE event_type = 'ChallengeCompleted.v1' AND aggregate_id = :id")
                .param("id", UUID.fromString(ended)).query(Long.class).single()).isEqualTo(1);
        // finished: enrolments are final
        mvc.perform(delete("/api/v1/challenges/" + ended + "/enrollments/me").with(ana.build())).andExpect(status().isConflict());
    }

    @Test
    void wellnessAdminsDefineAndPublishBadgeRules() throws Exception {
        TestJwts admin = TestJwts.employee(orgId, "/" + orgId).grant("WELLNESS_ADMIN:/" + orgId);
        String[] badges = {
                "{\"code\":\"FIRST_STEP\",\"name\":\"First step\",\"ruleType\":\"FIRST_ACTIVITY\",\"active\":true}",
                "{\"code\":\"WEEK_WARRIOR\",\"name\":\"Week warrior\",\"ruleType\":\"STREAK_REACHED\",\"threshold\":7,\"active\":true}",
                "{\"code\":\"MARATHON\",\"name\":\"Marathon\",\"ruleType\":\"TOTAL_QUANTITY\",\"threshold\":100000,"
                        + "\"activityType\":\"STEPS\",\"active\":true}",
                "{\"code\":\"FINISHER\",\"name\":\"Finisher\",\"ruleType\":\"CHALLENGE_COMPLETED\",\"active\":true}",
                "{\"code\":\"PODIUM\",\"name\":\"Podium\",\"ruleType\":\"TEAM_PODIUM\",\"active\":true}"};
        for (String badge : badges) {
            mvc.perform(post("/api/v1/badge-definitions").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                    .content(badge)).andExpect(status().is2xxSuccessful());
        }
        mvc.perform(post("/api/v1/badge-definitions").with(manager.build()).contentType(MediaType.APPLICATION_JSON)
                .content(badges[0].replace("FIRST_STEP", "MANAGER_BADGE"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/badge-definitions").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"BAD\",\"name\":\"Bad\",\"ruleType\":\"STREAK_REACHED\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(patch("/api/v1/badge-definitions/WEEK_WARRIOR").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Fortnight\",\"ruleType\":\"STREAK_REACHED\",\"threshold\":14,\"active\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.threshold").value(14));
        mvc.perform(get("/api/v1/badge-definitions").with(admin.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5));
        mvc.perform(post("/api/v1/badge-definitions/publish").with(admin.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rules").value(4));
        mvc.perform(post("/api/v1/badge-definitions/publish").with(admin.build()))
                .andExpect(jsonPath("$.ruleVersion").value(2));
    }

    private ResultActions join(TestJwts who, String id, String key, String body) throws Exception {
        return mvc.perform(post("/api/v1/challenges/" + id + "/enrollments").with(who.build()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String activeChallenge(LocalDate start, LocalDate end) throws Exception {
        String id = createChallenge(start, end);
        mvc.perform(post("/api/v1/challenges/" + id + "/publish").with(manager.build())).andExpect(status().isOk());
        return id;
    }

    private String createChallenge(LocalDate start, LocalDate end) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/v1/challenges").with(manager.build())
                        .contentType(MediaType.APPLICATION_JSON).content(challenge(buId, "Steps", "STEPS", start, end)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static String challenge(UUID scope, String name, String type, LocalDate start, LocalDate end) {
        return """
                {"scopeNodeId":"%s","name":"%s","teamLevel":"PROJECT","activityTypes":["%s"],"metric":"SUM_QUANTITY",
                 "dailyCap":20000,"goalValue":10000,"startDate":"%s","endDate":"%s","minTeamSize":5}"""
                .formatted(scope, name, type, start, end);
    }

    private void nodeRef(UUID id, String type, String path) {
        jdbc.sql("INSERT INTO node_ref (id, org_id, node_type, name, path) VALUES (:id, :org, :type, :name, :path)")
                .param("id", id).param("org", orgId).param("type", type).param("name", type).param("path", path).update();
    }

    private void inTenant(Runnable work) {
        TenantContext.runInTenant(orgId, () -> new TransactionTemplate(txManager).executeWithoutResult(s -> work.run()));
    }
}
