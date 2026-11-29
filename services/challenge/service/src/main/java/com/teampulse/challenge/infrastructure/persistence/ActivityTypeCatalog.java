package com.teampulse.challenge.infrastructure.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Minimal projection of the activity catalog ({@code ActivityTypeChanged}): challenge-service only needs
 * to know whether a type exists, is active and is sensitive (challenges must not use sensitive types,
 * rule P4).
 */
@Component
public class ActivityTypeCatalog {

    private final JdbcClient jdbc;

    public ActivityTypeCatalog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void upsert(UUID orgId, String code, boolean sensitive, boolean active) {
        jdbc.sql("""
                        INSERT INTO activity_type_ref (org_id, code, sensitive, active) VALUES (:org, :code, :sensitive, :active)
                        ON CONFLICT (org_id, code) DO UPDATE SET sensitive = EXCLUDED.sensitive, active = EXCLUDED.active""")
                .param("org", orgId).param("code", code).param("sensitive", sensitive).param("active", active)
                .update();
    }

    /** {@code true}/{@code false} for a known active type's sensitivity; empty if unknown or inactive. */
    public Optional<Boolean> sensitivity(UUID orgId, String code) {
        return jdbc.sql("SELECT sensitive FROM activity_type_ref WHERE org_id = :org AND code = :code AND active")
                .param("org", orgId).param("code", code)
                .query(Boolean.class)
                .optional();
    }
}
