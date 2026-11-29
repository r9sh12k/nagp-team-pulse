package com.teampulse.bff;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * web-bff: browser-facing backend-for-frontend (Backend.md §5.1, P1.7). No business logic lives here —
 * only session, CSRF, token relay, rate limits and resilience at the edge of the platform.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class WebBffApplication {

    public static void main(String[] args) {
        SpringApplication.run(WebBffApplication.class, args);
    }
}
