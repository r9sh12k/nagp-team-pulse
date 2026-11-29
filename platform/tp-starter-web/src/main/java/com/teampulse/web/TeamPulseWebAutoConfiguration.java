package com.teampulse.web;

import com.teampulse.web.correlation.CorrelationIdFilter;
import com.teampulse.web.error.ProblemDetailsExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;

/**
 * Registers the shared web infrastructure in every servlet-based TeamPulse service with zero
 * configuration (Backend.md P0.2 "done when").
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class TeamPulseWebAutoConfiguration {

    /**
     * Named explicitly: Spring Boot's own Problem Details handler would otherwise collide on the default
     * bean name. Boot's handler stays disabled ({@code spring.mvc.problemdetails.enabled} unset) because
     * this one already renders every error, including Spring MVC's own exceptions.
     */
    @Bean("teamPulseProblemDetailsExceptionHandler")
    @ConditionalOnMissingBean(ProblemDetailsExceptionHandler.class)
    ProblemDetailsExceptionHandler teamPulseProblemDetailsExceptionHandler() {
        return new ProblemDetailsExceptionHandler();
    }

    /** Runs first so every log line of the request, including security failures, carries the id. */
    @Bean
    FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>(new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
