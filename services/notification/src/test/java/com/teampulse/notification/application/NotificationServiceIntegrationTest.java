package com.teampulse.notification.application;

import com.teampulse.notification.domain.Notification;
import com.teampulse.notification.domain.NotificationType;
import com.teampulse.notification.infrastructure.persistence.NotificationRepository;
import com.teampulse.persistence.TeamPulsePersistenceAutoConfiguration;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.test.PostgresTestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration;
import org.springframework.boot.liquibase.autoconfigure.LiquibaseAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnectionAutoConfiguration;
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression test against a real PostgreSQL 18: creating a notification together with its email dispatch job.
 * The job is written with plain JDBC and references the notification by foreign key; without flushing the JPA
 * insert first, the database rejected it and the whole event rolled back — so no one received any notification
 * (found end to end: badges awarded and challenges published, but every inbox stayed empty).
 * Only the persistence slice is started (no SQS, SES or security). Skipped automatically without Docker.
 */
@SpringBootTest(classes = NotificationServiceIntegrationTest.Slice.class, properties = "spring.liquibase.enabled=true")
@Import(PostgresTestcontainersConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class NotificationServiceIntegrationTest {

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({ServiceConnectionAutoConfiguration.class, DataSourceAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class, JdbcClientAutoConfiguration.class, LiquibaseAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class, DataJpaRepositoriesAutoConfiguration.class,
            TransactionAutoConfiguration.class, TeamPulsePersistenceAutoConfiguration.class})
    @EnableJpaRepositories(basePackageClasses = NotificationRepository.class)
    @EntityScan(basePackageClasses = Notification.class)
    @Import(NotificationService.class)
    static class Slice {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired NotificationService notifications;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager txManager;

    @Test
    void createsTheInboxEntryAndItsEmailJobInOneTransaction() {
        UUID orgId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO recipient (id, org_id, email, display_name, timezone, home_path)
                        VALUES (:id, :org, 'ada@example.com', 'Ada', 'UTC', :path)""")
                .param("id", recipientId).param("org", orgId).param("path", "/" + orgId)
                .update();

        TransactionTemplate tx = new TransactionTemplate(txManager);
        Boolean created = TenantContext.callInTenant(orgId, () -> tx.execute(status -> notifications.notify(
                recipientId, NotificationType.BADGE_AWARDED, "badge:FIRST_STEPS", Map.of("badge", "First steps"))));
        Boolean duplicate = TenantContext.callInTenant(orgId, () -> tx.execute(status -> notifications.notify(
                recipientId, NotificationType.BADGE_AWARDED, "badge:FIRST_STEPS", Map.of("badge", "First steps"))));

        assertThat(created).isTrue();
        assertThat(duplicate).as("same reference key → no second notification").isFalse();
        assertThat(count("SELECT count(*) FROM notification WHERE recipient_id = :r", recipientId)).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM dispatch_job j JOIN notification n ON n.id = j.notification_id
                WHERE n.recipient_id = :r AND j.channel = 'EMAIL'""", recipientId)).isEqualTo(1);
    }

    private long count(String sql, UUID recipientId) {
        return jdbc.sql(sql).param("r", recipientId).query(Long.class).single();
    }
}
