package com.teampulse.persistence.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

/**
 * Supports the pre-deploy migration task (ADR-013): the service image is started once with profile
 * {@code migrate} (Liquibase enabled, migrator DB credentials, web server off). Liquibase runs during
 * context start-up; this runner then shuts the application down with exit code 0. A failed migration
 * fails the context start-up and the task exits non-zero, which stops the deployment before any
 * traffic shift.
 */
@AutoConfiguration
@ConditionalOnProperty(name = "teampulse.migrate-and-exit", havingValue = "true")
public class MigrateAndExitAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MigrateAndExitAutoConfiguration.class);

    @Bean
    ApplicationRunner migrateAndExit(ConfigurableApplicationContext context) {
        return args -> {
            log.info("Database migrations applied; exiting migration task");
            int code = SpringApplication.exit(context, () -> 0);
            System.exit(code);
        };
    }
}
