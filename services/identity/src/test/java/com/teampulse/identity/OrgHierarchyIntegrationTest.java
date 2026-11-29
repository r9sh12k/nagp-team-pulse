package com.teampulse.identity;

import com.teampulse.test.PostgresTestcontainersConfiguration;
import com.teampulse.test.TestJwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P1.1 against a real PostgreSQL 18 (Testcontainers): the API builds the hierarchy, the database rejects
 * level violations on its own, and non-admins are refused. Skipped automatically without Docker.
 */
@SpringBootTest(properties = {
        "spring.liquibase.enabled=true",
        "teampulse.auth.allow-ephemeral-keys=true",
        "teampulse.auth.bff-client.client-secret=test-secret-0123456789-abcdef",
        // A list replaces the configured one entirely (property sources do not merge lists): give full entries.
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
class OrgHierarchyIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private UUID orgId;

    @BeforeEach
    void createOrganization() {
        orgId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO org_node (id, org_id, node_type, code, name, path)
                        VALUES (:id, :id, 'ORG', :code, 'Test Org', :path)""")
                .param("id", orgId).param("code", "ORG-" + orgId.toString().substring(0, 8)).param("path", "/" + orgId)
                .update();
    }

    @Test
    void orgAdminBuildsTheHierarchyAndBrowsesIt() throws Exception {
        TestJwts admin = TestJwts.employee(orgId, "/" + orgId).grant("ORG_ADMIN:/" + orgId);

        mvc.perform(post("/api/v1/org/nodes").with(admin.build())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeType\":\"BU\",\"parentId\":\"" + orgId + "\",\"code\":\"DIGI\",\"name\":\"Digital\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.path").value(org.hamcrest.Matchers.startsWith("/" + orgId + "/")));

        mvc.perform(get("/api/v1/org/tree").with(admin.build()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.children[0].code").value("DIGI"));
    }

    @Test
    void nonAdminsCannotChangeTheHierarchy() throws Exception {
        TestJwts manager = TestJwts.employee(orgId, "/" + orgId).grant("MANAGER:/" + orgId + "/x");

        mvc.perform(post("/api/v1/org/nodes").with(manager.build())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeType\":\"BU\",\"parentId\":\"" + orgId + "\",\"code\":\"X\",\"name\":\"X\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void databaseRejectsAProjectDirectlyUnderTheOrganization() {
        UUID projectId = UUID.randomUUID();
        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO org_node (id, org_id, node_type, parent_id, parent_type, code, name, path)
                        VALUES (:id, :org, 'PROJECT', :org, 'ORG', 'BAD', 'Bad', :path)""")
                .param("id", projectId).param("org", orgId).param("path", "/" + orgId + "/" + projectId)
                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
