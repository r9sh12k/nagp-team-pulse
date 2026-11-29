package com.teampulse.bff;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Pre-deploy migration task of the BFF (ADR-013): with profile {@code migrate}, Liquibase creates the
 * Spring Session tables during start-up and the process exits. The BFF does not use the persistence
 * starter (it has no entities), hence this small runner.
 */
@Component
@Profile("migrate")
public class MigrateAndExitRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrateAndExitRunner.class);

    private final ConfigurableApplicationContext context;

    public MigrateAndExitRunner(ConfigurableApplicationContext context) {
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("bff_db migrations applied; exiting migration task");
        System.exit(SpringApplication.exit(context, () -> 0));
    }
}
