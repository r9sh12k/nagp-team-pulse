package com.teampulse.messaging.nodes;

import com.teampulse.persistence.tenant.TeamPulseTenantResolver;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.security.NodeDirectory;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.Optional;
import java.util.UUID;

/**
 * A service-local projection of the organization hierarchy ({@code node_ref}), fed by
 * {@code OrgNode*} events from identity-service. It backs the {@link NodeDirectory} used for scope
 * checks, so authorization never needs a synchronous call to identity (ADR-010).
 *
 * <p>All statements filter by {@code org_id} explicitly: this is plain JDBC, not tenant-filtered JPA.
 */
public class NodeRefStore implements NodeDirectory {

    private final JdbcClient jdbc;
    private final TeamPulseTenantResolver tenantResolver;

    public NodeRefStore(JdbcClient jdbc, TeamPulseTenantResolver tenantResolver) {
        this.jdbc = jdbc;
        this.tenantResolver = tenantResolver;
    }

    /** Inserts a node, or refreshes it if it is already known (redelivery-safe). */
    public void upsert(UUID orgId, UUID nodeId, String nodeType, String name, String path) {
        jdbc.sql("""
                        INSERT INTO node_ref (id, org_id, node_type, name, path, status, updated_at)
                        VALUES (:id, :org, :type, :name, :path, 'ACTIVE', now())
                        ON CONFLICT (id) DO UPDATE
                          SET name = EXCLUDED.name, path = EXCLUDED.path, updated_at = now()""")
                .param("id", nodeId).param("org", orgId).param("type", nodeType).param("name", name)
                .param("path", path)
                .update();
    }

    public void update(UUID orgId, UUID nodeId, String nodeType, String name, String path, String status) {
        jdbc.sql("""
                        INSERT INTO node_ref (id, org_id, node_type, name, path, status, updated_at)
                        VALUES (:id, :org, :type, :name, :path, :status, now())
                        ON CONFLICT (id) DO UPDATE
                          SET name = EXCLUDED.name, path = EXCLUDED.path, status = EXCLUDED.status, updated_at = now()""")
                .param("id", nodeId).param("org", orgId).param("type", nodeType).param("name", name)
                .param("path", path).param("status", status)
                .update();
    }

    /** Rewrites the paths of a moved node and its whole subtree. */
    public int rebase(UUID orgId, String oldPrefix, String newPrefix) {
        return jdbc.sql("""
                        UPDATE node_ref
                           SET path = :newPrefix || substring(path from char_length(:oldPrefix) + 1), updated_at = now()
                         WHERE org_id = :org AND (path = :oldPrefix OR path LIKE :oldPrefix || '/%')""")
                .param("org", orgId).param("oldPrefix", oldPrefix).param("newPrefix", newPrefix)
                .update();
    }

    public void archive(UUID orgId, UUID nodeId) {
        jdbc.sql("UPDATE node_ref SET status = 'ARCHIVED', updated_at = now() WHERE org_id = :org AND id = :id")
                .param("org", orgId).param("id", nodeId)
                .update();
    }

    /** Current path of an active node of the current tenant; nodes of other tenants are invisible. */
    @Override
    public Optional<String> currentPath(UUID nodeId) {
        UUID tenant = tenantResolver.resolveCurrentTenantIdentifier();
        if (TenantContext.SYSTEM.equals(tenant)) {
            return jdbc.sql("SELECT path FROM node_ref WHERE id = :id AND status = 'ACTIVE'")
                    .param("id", nodeId).query(String.class).optional();
        }
        return jdbc.sql("SELECT path FROM node_ref WHERE id = :id AND org_id = :org AND status = 'ACTIVE'")
                .param("id", nodeId).param("org", tenant).query(String.class).optional();
    }
}
