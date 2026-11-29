package com.teampulse.persistence;

import com.teampulse.persistence.idempotency.IdempotencyStore;
import com.teampulse.persistence.tenant.TeamPulseTenantResolver;
import org.hibernate.cfg.MultiTenancySettings;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the tenant resolver into Hibernate and exposes the idempotency store. Services get both
 * with zero configuration (Backend.md P0.2).
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
        "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration"
})
public class TeamPulsePersistenceAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    TeamPulseTenantResolver teamPulseTenantResolver() {
        return new TeamPulseTenantResolver();
    }

    @Bean
    HibernatePropertiesCustomizer teamPulseTenantCustomizer(TeamPulseTenantResolver resolver) {
        return properties -> properties.put(MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER, resolver);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({JdbcClient.class, JsonMapper.class})
    IdempotencyStore idempotencyStore(JdbcClient jdbcClient, JsonMapper jsonMapper) {
        return new IdempotencyStore(jdbcClient, jsonMapper);
    }
}
