package com.teampulse.messaging.nodes;

import com.teampulse.persistence.tenant.TeamPulseTenantResolver;
import com.teampulse.security.NodeDirectory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Enables the {@code node_ref} projection with {@code teampulse.node-directory.enabled=true}. The service
 * must include {@code classpath:db/changelog/platform/node-ref.sql} and subscribe its queue to the
 * {@code OrgNode*} events in {@code routing.yaml}.
 */
@AutoConfiguration(afterName = "com.teampulse.persistence.TeamPulsePersistenceAutoConfiguration")
@ConditionalOnProperty(name = "teampulse.node-directory.enabled", havingValue = "true")
public class NodeDirectoryAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(NodeDirectory.class)
    NodeRefStore nodeRefStore(JdbcClient jdbc, TeamPulseTenantResolver tenantResolver) {
        return new NodeRefStore(jdbc, tenantResolver);
    }

    @Bean
    NodeRefHandlers.Created nodeRefCreatedHandler(NodeRefStore store) {
        return new NodeRefHandlers.Created(store);
    }

    @Bean
    NodeRefHandlers.Updated nodeRefUpdatedHandler(NodeRefStore store) {
        return new NodeRefHandlers.Updated(store);
    }

    @Bean
    NodeRefHandlers.Moved nodeRefMovedHandler(NodeRefStore store) {
        return new NodeRefHandlers.Moved(store);
    }

    @Bean
    NodeRefHandlers.Archived nodeRefArchivedHandler(NodeRefStore store) {
        return new NodeRefHandlers.Archived(store);
    }
}
