package com.teampulse.tracking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * event-tracking-service: captures activity reliably (RDS + transactional outbox) and serves personal
 * progress and streaks (Backend.md §5.4, Phase 3, case-study steps ③④).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class EventTrackingApplication {

    public static void main(String[] args) {
        SpringApplication.run(EventTrackingApplication.class, args);
    }
}
