package com.teampulse.notification;

import com.teampulse.events.ChallengeEvents.BadgeAwarded;
import com.teampulse.events.ChallengeEvents.ChallengeCompleted;
import com.teampulse.events.ChallengeEvents.ChallengeProgressUpdated;
import com.teampulse.events.ChallengeEvents.ChallengePublished;
import com.teampulse.events.ChallengeEvents.ChallengeSnapshot;
import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.events.IdentityEvents.EmployeeProfile;
import com.teampulse.events.TrackingEvents.StreakMilestoneReached;
import com.teampulse.notification.application.EmailDispatcher;
import com.teampulse.notification.application.MilestoneService;
import com.teampulse.notification.application.ProjectionService;
import com.teampulse.notification.application.ReminderService;
import com.teampulse.notification.application.RetentionJob;
import com.teampulse.notification.application.port.EmailSender;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * notification-service end to end against PostgreSQL 18: inbox and preferences through the API, milestone
 * notifications from events, the reminder tick, email dispatch (retry, suppression) and the projections.
 * SES is replaced by an in-memory fake of the email port. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.liquibase.enabled=true",
        "spring.cloud.aws.region.static=eu-west-1",
        "teampulse.events.outbox.poll-interval=1h",
        "teampulse.notifications.dispatch-interval=1h"
})
@AutoConfigureMockMvc
@Import({PostgresTestcontainersConfiguration.class, NotificationApiIntegrationTest.Fakes.class})
@Testcontainers(disabledWithoutDocker = true)
class NotificationApiIntegrationTest {

    static {
        System.setProperty("aws.region", "eu-west-1"); // AWS clients are built but never called
    }

    static final List<String> SENT = new CopyOnWriteArrayList<>();
    static final AtomicBoolean SES_DOWN = new AtomicBoolean();

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        @Bean
        @Primary
        EmailSender fakeSes() {
            return (to, subject, body) -> {
                if (SES_DOWN.get()) {
                    throw new IllegalStateException("SES unavailable");
                }
                SENT.add(to + " | " + subject);
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired ProjectionService projections;
    @Autowired MilestoneService milestones;
    @Autowired ReminderService reminders;
    @Autowired EmailDispatcher dispatcher;
    @Autowired RetentionJob retention;

    private UUID orgId;
    private String teamPath;
    private UUID ana;
    private UUID ben;
    private UUID outsider;
    private TestJwts anaJwt;

    @BeforeEach
    void recipients() throws Exception {
        orgId = UUID.randomUUID();
        teamPath = "/" + orgId + "/" + UUID.randomUUID();
        ana = UUID.randomUUID();
        ben = UUID.randomUUID();
        outsider = UUID.randomUUID();
        inTenant(() -> {
            projections.upsertRecipient(profile(ana, "ana", teamPath));
            projections.upsertRecipient(profile(ana, "ana", teamPath)); // update of an existing recipient
            projections.upsertRecipient(profile(ben, "ben", teamPath));
            projections.upsertRecipient(profile(outsider, "olga", "/" + orgId + "/" + UUID.randomUUID()));
        });
        anaJwt = TestJwts.employee(ana, orgId, teamPath).timezone("UTC");
        // Quiet hours away from "now", so emails are due immediately
        LocalTime now = LocalTime.now(ZoneOffset.UTC);
        mvc.perform(put("/api/v1/me/notification-preferences").with(anaJwt.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailEnabled\":true,\"quietStart\":\"%s\",\"quietEnd\":\"%s\",\"emailOptOuts\":[]}"
                                .formatted(now.plusHours(3).withNano(0).withSecond(0), now.plusHours(4).withNano(0).withSecond(0))))
                .andExpect(status().isOk());
        SENT.clear();
        SES_DOWN.set(false);
    }

    @Test
    void milestonesLandInTheInboxAndAreSentByEmail() throws Exception {
        UUID habit = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        inTenant(() -> {
            projections.applyHabit(habit(habit, ana, "08:00", "ACTIVE", 1));
            milestones.onBadge(new BadgeAwarded(ana, "FIRST_STEP", "First step", 1, Instant.now(), teamPath));
            milestones.onBadge(new BadgeAwarded(ana, "FIRST_STEP", "First step", 1, Instant.now(), teamPath)); // dedupe
            milestones.onStreakMilestone(new StreakMilestoneReached(ana, habit, 7));
            milestones.onStreakMilestone(new StreakMilestoneReached(ana, UUID.randomUUID(), 30)); // unknown habit
            milestones.onChallengeProgress(progress(challenge, ana, null));
            milestones.onChallengeProgress(progress(challenge, ana, 60));
            milestones.onChallengeProgress(progress(challenge, ana, 100));
            milestones.onChallengeCompleted(new ChallengeCompleted(snapshot(challenge), List.of(), List.of(ana)));
            milestones.onBadge(new BadgeAwarded(UUID.randomUUID(), "X", "X", 1, Instant.now(), teamPath)); // unknown person
        });
        int[] fanOut = new int[1];
        inTenant(() -> fanOut[0] = milestones.onChallengePublished(new ChallengePublished(snapshot(challenge))));
        assertThat(fanOut[0]).isEqualTo(2); // ana and ben, not the outsider

        mvc.perform(get("/api/v1/me/notifications").with(anaJwt.build()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(7))
                .andExpect(jsonPath("$.unreadCount").value(7));

        dispatcher.dispatch();
        assertThat(SENT).filteredOn(s -> s.startsWith(email("ana"))).hasSize(7);

        String first = com.jayway.jsonpath.JsonPath.read(mvc.perform(get("/api/v1/me/notifications").with(anaJwt.build())
                .param("unread", "true").param("limit", "2")).andReturn().getResponse().getContentAsString(), "$.items[0].id");
        mvc.perform(post("/api/v1/me/notifications/" + first + "/read").with(anaJwt.build())).andExpect(status().is2xxSuccessful());
        mvc.perform(post("/api/v1/me/notifications/" + UUID.randomUUID() + "/read").with(anaJwt.build()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/me/notifications/read-all").with(anaJwt.build()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.marked").value(6));
        mvc.perform(get("/api/v1/me/notifications").with(anaJwt.build()).param("unread", "true"))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void preferencesControlEmailAndFailedEmailsAreRetried() throws Exception {
        mvc.perform(get("/api/v1/me/notification-preferences").with(anaJwt.build())).andExpect(status().isOk())
                .andExpect(jsonPath("$.emailEnabled").value(true));
        LocalTime now = LocalTime.now(ZoneOffset.UTC);
        mvc.perform(put("/api/v1/me/notification-preferences").with(anaJwt.build()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"emailEnabled\":true,\"quietStart\":\"%s\",\"quietEnd\":\"%s\",\"emailOptOuts\":[\"BADGE_AWARDED\"]}"
                                .formatted(now.plusHours(3).withNano(0).withSecond(0), now.plusHours(4).withNano(0).withSecond(0))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.emailOptOuts[0]").value("BADGE_AWARDED"));

        inTenant(() -> {
            milestones.onBadge(new BadgeAwarded(ana, "OPTED_OUT", "No email", 1, Instant.now(), teamPath));
            milestones.onChallengeCompleted(new ChallengeCompleted(snapshot(UUID.randomUUID()), List.of(), List.of(ana)));
        });
        assertThat(jobs("PENDING")).isEqualTo(1); // the badge stays in the inbox only

        SES_DOWN.set(true);
        dispatcher.dispatch();
        assertThat(SENT).noneMatch(s -> s.startsWith(email("ana")));
        assertThat(jdbc.sql("SELECT max(d.attempts) FROM dispatch_job d JOIN notification n ON n.id = d.notification_id WHERE n.recipient_id = :r")
                .param("r", ana).query(Integer.class).single()).isEqualTo(1);

        // A bounced address is suppressed: the job finishes without sending
        jdbc.sql("UPDATE dispatch_job SET next_attempt_at = now() WHERE status = 'PENDING'").update();
        jdbc.sql("INSERT INTO email_suppression (email, reason) VALUES (:email, 'BOUNCE') ON CONFLICT DO NOTHING")
                .param("email", email("ana")).update();
        SES_DOWN.set(false);
        dispatcher.dispatch();
        assertThat(SENT).noneMatch(s -> s.startsWith(email("ana")));
        assertThat(jobs("SUPPRESSED")).isEqualTo(1);
    }

    @Test
    void theReminderTickNotifiesOncePerHabitAndDayUnlessDone() {
        UUID due = UUID.randomUUID();
        UUID done = UUID.randomUUID();
        UUID paused = UUID.randomUUID();
        Instant slot = LocalDate.now(ZoneOffset.UTC).atTime(9, 0).toInstant(ZoneOffset.UTC);
        inTenant(() -> {
            projections.applyHabit(habit(due, ben, "09:05", "ACTIVE", 1));
            projections.applyHabit(habit(done, ben, "09:10", "ACTIVE", 1));
            projections.applyHabit(habit(paused, ben, "09:10", "ACTIVE", 1));
            projections.applyHabit(habit(paused, ben, "09:10", "PAUSED", 2));
            projections.markCompleted(done, LocalDate.now(ZoneOffset.UTC));
            projections.markCompleted(done, LocalDate.now(ZoneOffset.UTC)); // idempotent
        });

        assertThat(reminders.onTick(slot.plus(2, ChronoUnit.MINUTES))).isEqualTo(1); // a late tick still hits the slot
        assertThat(reminders.onTick(slot)).isZero(); // delivered twice: no duplicate
        assertThat(reminders.onTick(slot.minus(1, ChronoUnit.HOURS))).isZero();
    }

    @Test
    void movesErasureAndRetention() {
        inTenant(() -> {
            projections.moveRecipient(ben, "/" + orgId + "/" + UUID.randomUUID());
            projections.moveRecipient(UUID.randomUUID(), teamPath); // unknown: ignored
            milestones.onBadge(new BadgeAwarded(ben, "B", "Badge", 1, Instant.now(), teamPath));
            projections.erase(ben);
        });
        assertThat(jdbc.sql("SELECT count(*) FROM recipient WHERE id = :id").param("id", ben).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM outbox WHERE event_type = 'ErasureCompleted.v1'").query(Long.class).single())
                .isPositive();
        retention.purge();
    }

    private long jobs(String status) {
        return jdbc.sql("""
                        SELECT count(*) FROM dispatch_job d JOIN notification n ON n.id = d.notification_id
                        WHERE n.recipient_id = :r AND d.status = :s""")
                .param("r", ana).param("s", status).query(Long.class).single();
    }

    /** Unique per test: suppressions and emails must not leak between tests sharing one database. */
    private EmployeeProfile profile(UUID id, String name, String homePath) {
        return new EmployeeProfile(id, "E-" + name, email(name), name, "UTC", homePath);
    }

    private String email(String name) {
        return name + "." + orgId.toString().substring(0, 8) + "@acme.test";
    }

    private static HabitSnapshot habit(UUID id, UUID owner, String reminder, String status, long version) {
        return new HabitSnapshot(id, owner, "STEPS", "STEPS", new BigDecimal("8000"), "DAILY", reminder, "UTC", status, version);
    }

    private static ChallengeProgressUpdated progress(UUID challenge, UUID employee, Integer pct) {
        return new ChallengeProgressUpdated(challenge, employee, new BigDecimal("5000"), pct, UUID.randomUUID(),
                new BigDecimal("20000"), 6);
    }

    private ChallengeSnapshot snapshot(UUID challenge) {
        return new ChallengeSnapshot(challenge, "December Step-Up", UUID.randomUUID(), teamPath, "PROJECT",
                List.of("STEPS"), "SUM_QUANTITY", null, new BigDecimal("10000"), LocalDate.now(), LocalDate.now().plusDays(10),
                5, "ACTIVE", 1);
    }

    private void inTenant(Runnable work) {
        TenantContext.runInTenant(orgId, () -> new TransactionTemplate(txManager).executeWithoutResult(s -> work.run()));
    }
}
