package com.teampulse.insight;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * insight-service: useful analytics that never expose individuals (Backend.md §5.6, Phase 5,
 * case-study step ⑦). A pure read side over {@code tp-insights}; it owns no relational database.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class InsightServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InsightServiceApplication.class, args);
    }
}
