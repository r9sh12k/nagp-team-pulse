package com.teampulse.observability;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Contributes the platform-wide runtime defaults of Backend.md §9.2/§9.3 as the <em>lowest</em>
 * precedence property source, so every service starts with identical, production-grade settings and
 * can still override any of them in its own {@code application.yml} or environment.
 */
public class TeamPulseDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String SOURCE_NAME = "teampulseDefaults";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addLast(new MapPropertySource(SOURCE_NAME, defaults()));
    }

    static Map<String, Object> defaults() {
        Map<String, Object> d = new LinkedHashMap<>();
        // Runtime: virtual threads + graceful shutdown inside the ECS stopTimeout of 30 s.
        d.put("spring.threads.virtual.enabled", "true");
        d.put("spring.lifecycle.timeout-per-shutdown-phase", "25s");
        d.put("server.shutdown", "graceful");

        // Persistence conventions (ADR-012) and migrations as a pre-deploy task (ADR-013).
        d.put("spring.jpa.open-in-view", "false");
        d.put("spring.jpa.hibernate.ddl-auto", "validate");
        d.put("spring.jpa.properties.hibernate.jdbc.batch_size", "50");
        d.put("spring.jpa.properties.hibernate.order_inserts", "true");
        d.put("spring.jpa.properties.hibernate.order_updates", "true");
        d.put("spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch", "true");
        d.put("spring.liquibase.enabled", "false");
        d.put("spring.datasource.hikari.maximum-pool-size", "10");
        d.put("spring.datasource.hikari.connection-timeout", "2000");

        // Management on a separate port that the ALB never routes (Backend.md §10.4).
        d.put("management.server.port", "8081");
        d.put("management.endpoints.web.exposure.include", "health,info");
        d.put("management.endpoint.health.probes.enabled", "true");
        d.put("management.metrics.tags.service", "${spring.application.name:unknown}");
        d.put("management.metrics.tags.env", "${TP_ENV:local}");
        d.put("management.tracing.sampling.probability", "${TP_TRACE_SAMPLING:0.1}");
        // OTLP export to the ADOT sidecar in AWS; TP_OTLP_EXPORT=false where no collector runs (local stack).
        d.put("management.otlp.metrics.export.enabled", "${TP_OTLP_EXPORT:true}");
        d.put("management.tracing.export.enabled", "${TP_OTLP_EXPORT:true}");
        d.put("management.otlp.metrics.export.url", "${OTEL_EXPORTER_OTLP_ENDPOINT:http://localhost:4318}/v1/metrics");
        d.put("management.opentelemetry.tracing.export.otlp.endpoint",
                "${OTEL_EXPORTER_OTLP_ENDPOINT:http://localhost:4318}/v1/traces");

        // Structured JSON logs (ECS format) with service/env; never payloads (Backend.md §9.3).
        d.put("logging.structured.format.console", "ecs");
        d.put("logging.structured.ecs.service.name", "${spring.application.name:unknown}");
        d.put("logging.structured.ecs.service.environment", "${TP_ENV:local}");

        // OpenAPI spec of the public API only (no /internal/**); Swagger UI is served once, by the local gateway.
        d.put("springdoc.api-docs.path", "/v3/api-docs");
        d.put("springdoc.paths-to-match", "/api/**");
        d.put("springdoc.swagger-ui.enabled", "false");
        return d;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
