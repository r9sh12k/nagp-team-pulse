package com.teampulse.identity;

import com.teampulse.test.PostgresTestcontainersConfiguration;
import com.teampulse.test.TestJwts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import jakarta.servlet.http.Cookie;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Email + password sign-in end to end against PostgreSQL 18: the login page, the OAuth 2.1 authorization-code
 * flow with PKCE that the BFF runs (authorize → login → code → token), and the refusals — wrong password, unknown
 * email (indistinguishable), lockout after repeated failures. Skipped automatically without Docker.
 */
@SpringBootTest(properties = {
        "spring.liquibase.enabled=true",
        "teampulse.auth.issuer=http://localhost",
        "teampulse.auth.allow-ephemeral-keys=true",
        "teampulse.auth.bff-client.client-secret=" + PasswordLoginIntegrationTest.BFF_SECRET,
        "teampulse.auth.bff-client.redirect-uris[0]=" + PasswordLoginIntegrationTest.REDIRECT,
        "teampulse.auth.service-clients[0].client-id=event-tracking-service",
        "teampulse.auth.service-clients[0].client-secret=test-secret-0123456789-abcdef",
        "teampulse.auth.service-clients[0].scopes=internal:habit.read",
        "teampulse.auth.password-login.max-failed-attempts=3",
        "teampulse.bootstrap.enabled=true",
        "teampulse.bootstrap.admin-email=" + PasswordLoginIntegrationTest.ADMIN,
        "teampulse.bootstrap.admin-initial-password=" + PasswordLoginIntegrationTest.PASSWORD,
        "spring.cloud.aws.region.static=eu-west-1",
        "teampulse.events.outbox.poll-interval=1h"
})
@AutoConfigureMockMvc
@Import(PostgresTestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
class PasswordLoginIntegrationTest {

    static final String ADMIN = "first.admin@acme.example";
    static final String PASSWORD = "TeamPulse@2026";
    static final String BFF_SECRET = "test-bff-secret-0123456789-abcdef";
    static final String REDIRECT = "http://localhost:8088/bff/login/oauth2/code/teampulse";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void loginPageIsTeamPulsesOwnFormWithCsrfAndNoScript() throws Exception {
        String html = mvc.perform(get("/auth/login")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("name=\"email\"", "name=\"password\"", "name=\"_csrf\"", "action=\"/auth/login\"");
        assertThat(html).doesNotContain("<script", "oauth2/authorization"); // email + password only, no SSO link
    }

    @Test
    void authorizationCodeFlowWithPkceAfterAPasswordSignIn() throws Exception {
        // Spring Session keys the session by its cookie (like a browser would send it), not by MockHttpSession
        Map<String, Cookie> jar = new HashMap<>();
        String verifier = "verifier-" + UUID.randomUUID() + UUID.randomUUID();
        String challenge = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));

        // 1. The BFF sends the browser to /authorize: no session yet → the login page
        MvcResult start = browser(jar, get("/auth/oauth2/authorize").accept("text/html")
                .queryParam("response_type", "code").queryParam("client_id", "web-bff")
                .queryParam("redirect_uri", REDIRECT).queryParam("scope", "openid profile")
                .queryParam("state", "s1").queryParam("code_challenge", challenge)
                .queryParam("code_challenge_method", "S256"));
        assertThat(start.getResponse().getRedirectedUrl()).endsWith("/auth/login");

        // 2. Email + password (case-insensitive email) → back to the saved authorize request
        MvcResult login = browser(jar, post("/auth/login").with(csrf())
                .param("email", ADMIN.toUpperCase()).param("password", PASSWORD));
        String resumed = login.getResponse().getRedirectedUrl();
        assertThat(resumed).contains("/auth/oauth2/authorize");

        // 3. Authorize again with the session → redirect to the BFF with a code
        MvcResult authorize = browser(jar, get(URI.create(resumed))); // already encoded: not a URI template
        String callback = authorize.getResponse().getRedirectedUrl();
        assertThat(callback).startsWith(REDIRECT).contains("state=s1");
        String code = UriComponentsBuilder.fromUriString(callback).build().getQueryParams().getFirst("code");

        // 4. The BFF exchanges the code (client auth + PKCE verifier) for tokens
        String body = mvc.perform(post("/auth/oauth2/token").with(httpBasic("web-bff", BFF_SECRET))
                        .param("grant_type", "authorization_code").param("code", code)
                        .param("redirect_uri", REDIRECT).param("code_verifier", verifier))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).as("token response").contains("access_token");
        JsonNode tokens = json.readTree(body);
        assertThat(tokens.get("access_token").asString()).isNotBlank();
        assertThat(tokens.get("refresh_token").asString()).isNotBlank();
        JsonNode claims = json.readTree(Base64.getUrlDecoder().decode(tokens.get("access_token").asString().split("\\.")[1]));
        UUID adminId = jdbc.sql("SELECT id FROM employee WHERE email = :e").param("e", ADMIN).query(UUID.class).single();
        assertThat(claims.get("sub").asString()).isEqualTo(adminId.toString());
        assertThat(claims.get("grants").toString()).contains("ORG_ADMIN:");
        JsonNode idToken = json.readTree(Base64.getUrlDecoder().decode(tokens.get("id_token").asString().split("\\.")[1]));
        assertThat(idToken.has("auth_time")).as("auth_time from the password factor").isTrue();
    }

    @Test
    void wrongPasswordAndUnknownEmailLookTheSameAndRepeatedFailuresLock() throws Exception {
        mvc.perform(post("/auth/login").with(csrf()).param("email", "nobody@acme.example").param("password", "whatever123"))
                .andExpect(redirectedUrl("/auth/login?error=invalid"));
        mvc.perform(post("/auth/login").with(csrf()).param("email", ADMIN).param("password", ""))
                .andExpect(redirectedUrl("/auth/login?error=invalid"));
        mvc.perform(post("/auth/login").param("email", ADMIN).param("password", PASSWORD))
                .andExpect(status().isForbidden()); // no CSRF token

        String locked = "locked.user@acme.example";
        UUID org = jdbc.sql("SELECT id FROM org_node WHERE node_type = 'ORG' LIMIT 1").query(UUID.class).single();
        UUID employee = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO employee (id, org_id, employee_no, email, display_name, timezone, status)
                        VALUES (:id, :org, 'LOCK-1', :email, 'Locked User', 'UTC', 'ACTIVE')""")
                .param("id", employee).param("org", org).param("email", locked).update();
        jdbc.sql("""
                        INSERT INTO employee_credential (employee_id, org_id, password_hash, password_changed_at)
                        SELECT :id, org_id, password_hash, now() FROM employee_credential
                        WHERE employee_id = (SELECT id FROM employee WHERE email = :admin)""")
                .param("id", employee).param("admin", ADMIN).update();

        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/auth/login").with(csrf()).param("email", locked).param("password", "wrong-password-1"))
                    .andExpect(redirectedUrl("/auth/login?error=invalid"));
        }
        mvc.perform(post("/auth/login").with(csrf()).param("email", locked).param("password", "wrong-password-1"))
                .andExpect(redirectedUrl("/auth/login?error=locked"));
        // Even the right password is refused while locked
        mvc.perform(post("/auth/login").with(csrf()).param("email", locked).param("password", PASSWORD))
                .andExpect(redirectedUrl("/auth/login?error=locked"));
        mvc.perform(get("/auth/login").param("error", "locked"))
                .andExpect(content().string(containsString("locked")));
    }

    @Test
    void adminSetsAPasswordAndTheEmployeeChangesItThemselves() throws Exception {
        UUID org = jdbc.sql("SELECT org_id FROM employee WHERE email = :e").param("e", ADMIN).query(UUID.class).single();
        UUID adminId = jdbc.sql("SELECT id FROM employee WHERE email = :e").param("e", ADMIN).query(UUID.class).single();
        UUID hire = UUID.randomUUID();
        String hireEmail = "new.hire@acme.example";
        jdbc.sql("""
                        INSERT INTO employee (id, org_id, employee_no, email, display_name, timezone, status)
                        VALUES (:id, :org, 'HIRE-1', :email, 'New Hire', 'UTC', 'ACTIVE')""")
                .param("id", hire).param("org", org).param("email", hireEmail).update();
        TestJwts admin = TestJwts.employee(adminId, org, "/" + org).grant("ORG_ADMIN:/" + org);
        TestJwts newHire = TestJwts.employee(hire, org, "/" + org);

        mvc.perform(put("/api/v1/employees/" + hire + "/password").with(admin.build())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"short1\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/employees/" + adminId + "/password").with(admin.build())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"Another@2026x\"}"))
                .andExpect(status().isForbidden()); // never your own through the admin path
        mvc.perform(put("/api/v1/employees/" + hire + "/password").with(newHire.build())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"Welcome@2026x\"}"))
                .andExpect(status().isForbidden()); // ORG_MANAGE only
        mvc.perform(put("/api/v1/employees/" + hire + "/password").with(admin.build())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"Welcome@2026x\"}"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT password_hash FROM employee_credential WHERE employee_id = :id").param("id", hire)
                .query(String.class).single()).startsWith("{bcrypt}").doesNotContain("Welcome");
        mvc.perform(post("/auth/login").with(csrf()).param("email", hireEmail).param("password", "Welcome@2026x"))
                .andExpect(redirectedUrl("/"));

        mvc.perform(post("/api/v1/me/password").with(newHire.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"wrong-one-123\",\"newPassword\":\"Mine@2026xyz\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/me/password").with(newHire.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Welcome@2026x\",\"newPassword\":\"Mine@2026xyz\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/auth/login").with(csrf()).param("email", hireEmail).param("password", "Welcome@2026x"))
                .andExpect(redirectedUrl("/auth/login?error=invalid"));
        mvc.perform(post("/auth/login").with(csrf()).param("email", hireEmail).param("password", "Mine@2026xyz"))
                .andExpect(redirectedUrl("/"));
        assertThat(jdbc.sql("SELECT count(*) FROM audit_event WHERE target_id = :id AND action IN ('PASSWORD_SET','PASSWORD_CHANGED')")
                .param("id", hire).query(Long.class).single()).isEqualTo(2);
    }

    /** Performs a request with the cookies collected so far and keeps the ones it sets. */
    private MvcResult browser(Map<String, Cookie> jar, MockHttpServletRequestBuilder request) throws Exception {
        if (!jar.isEmpty()) {
            request.cookie(jar.values().toArray(Cookie[]::new));
        }
        MvcResult result = mvc.perform(request).andExpect(status().is3xxRedirection()).andReturn();
        for (Cookie c : result.getResponse().getCookies()) {
            jar.put(c.getName(), c);
        }
        return result;
    }
}
