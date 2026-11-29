package com.teampulse.test;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * PostgreSQL 18 for integration tests (ADR-027). Import it with
 * {@code @Import(PostgresTestcontainersConfiguration.class)}; {@link ServiceConnection} wires the
 * datasource automatically. Tests never depend on a running docker-compose stack.
 *
 * <p>Annotate test classes with {@code @Testcontainers(disabledWithoutDocker = true)} so the suite
 * still runs (skipping these tests) on machines without Docker.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestcontainersConfiguration {

    public static final String POSTGRES_IMAGE = "postgres:18-alpine";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(POSTGRES_IMAGE);
    }
}
