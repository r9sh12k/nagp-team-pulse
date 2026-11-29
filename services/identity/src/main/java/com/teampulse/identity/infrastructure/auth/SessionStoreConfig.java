package com.teampulse.identity.infrastructure.auth;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.session.jdbc.config.annotation.SpringSessionTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/**
 * Gives Spring Session JDBC (the login session of the Authorization Server) its own plain JDBC
 * transaction manager.
 * <p>
 * Without it Spring Session uses the application's JPA transaction manager. Opening a JPA transaction
 * resolves the Hibernate tenant, the tenant resolver reads the security context, and the security
 * context is loaded from the very session being read: a re-entrant loop that failed every login request.
 * Session rows are not tenant data, so they never need Hibernate.
 * <p>
 * Declaring a second transaction manager makes Spring Boot back off from its own, so the JPA one used by
 * {@code @Transactional} is declared here explicitly and marked primary.
 */
@Configuration(proxyBeanMethods = false)
class SessionStoreConfig {

    @Bean
    @Primary
    JpaTransactionManager transactionManager(EntityManagerFactory entityManagerFactory,
                                             ObjectProvider<TransactionManagerCustomizers> customizers) {
        JpaTransactionManager manager = new JpaTransactionManager(entityManagerFactory);
        customizers.ifAvailable(c -> c.customize(manager));
        return manager;
    }

    @Bean
    @SpringSessionTransactionManager
    PlatformTransactionManager springSessionTransactionManager(DataSource dataSource) {
        return new JdbcTransactionManager(dataSource);
    }
}
