package com.teampulse.persistence.tenant;

import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

import java.util.UUID;

/**
 * Resolves the Hibernate tenant for {@code @TenantId} columns (ADR-007), in this order:
 * <ol>
 *   <li>a tenant explicitly bound through {@link TenantContext} (consumers, jobs, internal APIs);</li>
 *   <li>the {@code org} claim of the current employee's access token;</li>
 *   <li>otherwise {@link #UNBOUND} — a tenant id that matches no row.</li>
 * </ol>
 * The fallback <em>fails closed</em>: Hibernate also opens sessions where no tenant can exist (for example
 * Spring Data validating queries at start-up), so throwing there would break the application, while a
 * query that accidentally runs without a tenant still sees nothing. Code paths that write must bind a
 * tenant; the outbox writer refuses to publish for {@link #UNBOUND} or the system tenant.
 */
public class TeamPulseTenantResolver implements CurrentTenantIdentifierResolver<UUID> {

    /** Matches no organization: reads return nothing, so missing tenant binding can never leak data. */
    public static final UUID UNBOUND = new UUID(0L, 1L);

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        return TenantContext.bound()
                .or(() -> CurrentUser.find().map(TeamPulsePrincipal::orgId))
                .orElse(UNBOUND);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }

    @Override
    public boolean isRoot(UUID tenantId) {
        return TenantContext.SYSTEM.equals(tenantId);
    }
}
