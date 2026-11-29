package com.teampulse.identity;

import com.jayway.jsonpath.JsonPath;
import com.teampulse.identity.application.erasure.ErasureTracker;
import com.teampulse.test.PostgresTestcontainersConfiguration;
import com.teampulse.test.TestJwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * identity-service end to end against PostgreSQL 18: organisation tree, people, role grants, audit log, HRIS CSV
 * import and the erasure saga, through the HTTP API with org-admin tokens. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.liquibase.enabled=true",
        "teampulse.auth.allow-ephemeral-keys=true",
        "teampulse.auth.bff-client.client-secret=test-secret-0123456789-abcdef",
        "teampulse.auth.service-clients[0].client-id=event-tracking-service",
        "teampulse.auth.service-clients[0].client-secret=test-secret-0123456789-abcdef",
        "teampulse.auth.service-clients[0].scopes=internal:habit.read",
        "spring.cloud.aws.region.static=eu-west-1",
        "teampulse.events.outbox.poll-interval=1h"
})
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
class IdentityApiIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired ErasureTracker erasure;
    @Value("${teampulse.erasure.expected-services}") List<String> expectedServices;

    private UUID orgId;
    private TestJwts admin;

    @BeforeEach
    void organisation() {
        orgId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO org_node (id, org_id, node_type, code, name, path)
                        VALUES (:id, :id, 'ORG', :code, 'Acme', :path)""")
                .param("id", orgId).param("code", "ORG-" + orgId.toString().substring(0, 8)).param("path", "/" + orgId)
                .update();
        admin = TestJwts.employee(orgId, "/" + orgId).grant("ORG_ADMIN:/" + orgId);
    }

    @Test
    void adminsBuildReshapeAndArchiveTheTree() throws Exception {
        String bu = createNode("BU", orgId.toString(), "DIGI", "Digital");
        String accountA = createNode("ACCOUNT", bu, "CONTOSO", "Contoso");
        String accountB = createNode("ACCOUNT", bu, "FABRIKAM", "Fabrikam");
        String project = createNode("PROJECT", accountA, "PHX", "Phoenix");

        MvcResult node = mvc.perform(get("/api/v1/org/nodes/" + project).with(admin.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Phoenix")).andReturn();
        MvcResult renamed = mvc.perform(patch("/api/v1/org/nodes/" + project).with(admin.build())
                        .header("If-Match", node.getResponse().getHeader("ETag")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Phoenix 2\",\"costCentre\":\"CC-1\",\"startDate\":\"%s\"}"
                                .formatted(LocalDate.now())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Phoenix 2")).andReturn();

        mvc.perform(post("/api/v1/org/nodes/" + project + "/move").with(admin.build())
                        .header("If-Match", renamed.getResponse().getHeader("ETag")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newParentId\":\"" + accountB + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/org/tree").with(admin.build()).param("rootId", bu).param("depth", "3"))
                .andExpect(status().isOk());

        // A PROJECT cannot hold another PROJECT
        mvc.perform(post("/api/v1/org/nodes").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content(nodeJson("PROJECT", project, "BAD", "Bad")))
                .andExpect(status().is4xxClientError());

        mvc.perform(post("/api/v1/org/nodes/" + accountB + "/archive").with(admin.build()).param("cascade", "true"))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/v1/org/nodes/" + project).with(admin.build()))
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }

    @Test
    void adminsOnboardManageAndOffboardPeople() throws Exception {
        String project = createNode("PROJECT", createNode("ACCOUNT", createNode("BU", orgId.toString(), "B1", "B1"),
                "A1", "A1"), "P1", "P1");
        String other = createNode("PROJECT", createNode("ACCOUNT", createNode("BU", orgId.toString(), "B2", "B2"),
                "A2", "A2"), "P2", "P2");

        MvcResult created = mvc.perform(post("/api/v1/employees").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"employeeNo":"E-100","email":"Dana.Lee@Acme.test","displayName":"Dana Lee",
                                 "timezone":"Europe/London","homeNodeId":"%s","projectRole":"Developer"}""".formatted(project)))
                .andExpect(status().isCreated()).andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        mvc.perform(post("/api/v1/employees").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeNo\":\"E-100\",\"email\":\"x@acme.test\",\"displayName\":\"Dup\"}"))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/employees").with(admin.build()).param("q", "dana").param("status", "ACTIVE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        MvcResult one = mvc.perform(get("/api/v1/employees/" + id).with(admin.build()))
                .andExpect(status().isOk()).andReturn();
        mvc.perform(patch("/api/v1/employees/" + id).with(admin.build())
                        .header("If-Match", one.getResponse().getHeader("ETag")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Dana L.\",\"timezone\":\"Asia/Kolkata\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("Dana L."));
        mvc.perform(put("/api/v1/employees/" + id + "/primary-membership").with(admin.build())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeId\":\"%s\",\"projectRole\":\"Lead\",\"effectiveFrom\":\"%s\"}"
                                .formatted(other, LocalDate.now())))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/employees/" + id + "/password").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Correct-Horse-42\"}"))
                .andExpect(status().isNoContent());

        // The person themself
        TestJwts dana = TestJwts.employee(UUID.fromString(id), orgId, "/" + orgId);
        mvc.perform(get("/api/v1/me").with(dana.build())).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("dana.lee@acme.test"));

        // Roles: grant, list, no self-grant, revoke
        MvcResult granted = mvc.perform(post("/api/v1/role-assignments").with(admin.build())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"%s\",\"role\":\"MANAGER\",\"scopeNodeId\":\"%s\"}".formatted(id, other)))
                .andExpect(status().isCreated()).andReturn();
        String grantId = JsonPath.read(granted.getResponse().getContentAsString(), "$.id");
        mvc.perform(post("/api/v1/role-assignments").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"%s\",\"role\":\"WELLNESS_ADMIN\",\"scopeNodeId\":\"%s\"}"
                                .formatted(admin.employeeId(), orgId)))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/v1/role-assignments").with(admin.build()).param("employeeId", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(delete("/api/v1/role-assignments/" + grantId).with(admin.build())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/role-assignments").with(admin.build()).param("employeeId", id).param("includeRevoked", "true"))
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/v1/roles").with(admin.build())).andExpect(status().isOk());

        // Offboarding opens the erasure saga; every expected service confirms
        mvc.perform(post("/api/v1/employees/" + id + "/offboard").with(admin.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LEAVER"));
        mvc.perform(get("/api/v1/employees").with(admin.build()).param("status", "LEAVER"))
                .andExpect(jsonPath("$.items.length()").value(1));
        UUID employeeId = UUID.fromString(id);
        erasure.confirm(UUID.randomUUID(), "habit-service"); // unknown request: ignored
        expectedServices.forEach(service -> erasure.confirm(employeeId, service));
        assertThat(jdbc.sql("SELECT completed_at IS NOT NULL FROM erasure_request WHERE employee_id = :e")
                .param("e", employeeId).query(Boolean.class).single()).isTrue();
        erasure.refreshOverdue();

        // Everything above is in the audit log, filterable by actor and date
        mvc.perform(get("/api/v1/audit-events").with(admin.build()).param("actor", admin.employeeId().toString())
                        .param("from", LocalDate.now().minusDays(1).toString()).param("to", LocalDate.now().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(org.hamcrest.Matchers.greaterThan(3)));
    }

    @Test
    void hrisCsvImportUpsertsAndReportsRowErrors() throws Exception {
        String project = createNode("PROJECT", createNode("ACCOUNT", createNode("BU", orgId.toString(), "B", "B"),
                "A", "A"), "P", "P");
        String csv = """
                employee_no,email,display_name,timezone,home_node_id,project_role
                H-1,ana@acme.test,Ana,Europe/Paris,%s,QA
                H-2,ben@acme.test,Ben,,%s,
                H-3,not-an-email,Broken,UTC,,
                """.formatted(project, project);

        String done = runImport(csv);
        assertThat(JsonPath.<String>read(done, "$.status")).isEqualTo("COMPLETED");
        assertThat(JsonPath.<Integer>read(done, "$.importedRows")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(done, "$.failedRows")).isEqualTo(1);
        // Importing the same file again creates no duplicates
        runImport(csv);
        assertThat(jdbc.sql("SELECT count(*) FROM employee WHERE org_id = :o AND employee_no LIKE 'H-%'")
                .param("o", orgId).query(Long.class).single()).isEqualTo(2);

        String wrongHeader = runImport("name,email\nAna,ana@acme.test\n");
        assertThat(JsonPath.<String>read(wrongHeader, "$.status")).isEqualTo("FAILED");
    }

    private String runImport(String csv) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "people.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        MvcResult accepted = mvc.perform(multipart("/api/v1/employee-imports").file(file).with(admin.build()))
                .andExpect(status().isAccepted()).andReturn();
        String jobId = JsonPath.read(accepted.getResponse().getContentAsString(), "$.id");
        for (int i = 0; i < 100; i++) {
            String body = mvc.perform(get("/api/v1/employee-imports/" + jobId).with(admin.build()))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            String state = JsonPath.read(body, "$.status");
            if (!state.equals("PENDING") && !state.equals("RUNNING")) {
                return body;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("import did not finish");
    }

    private String createNode(String type, String parentId, String code, String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/org/nodes").with(admin.build()).contentType(MediaType.APPLICATION_JSON)
                        .content(nodeJson(type, parentId, code, name)))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static String nodeJson(String type, String parentId, String code, String name) {
        return "{\"nodeType\":\"%s\",\"parentId\":\"%s\",\"code\":\"%s\",\"name\":\"%s\"}".formatted(type, parentId, code, name);
    }
}
