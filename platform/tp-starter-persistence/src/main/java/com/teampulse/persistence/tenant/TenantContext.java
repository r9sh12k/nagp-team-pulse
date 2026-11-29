package com.teampulse.persistence.tenant;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Explicit tenant binding for work that runs outside a user request: event consumers (tenant from the
 * envelope's {@code orgId}), scheduled jobs and internal service-to-service endpoints.
 *
 * <p>{@link #callAsSystem} is the separate, audited code path for cross-tenant work required by
 * ADR-007 (e.g. login-time employee lookup). The system tenant may <strong>read</strong> across
 * tenants; entities must never be inserted while it is bound.
 */
public final class TenantContext {

    /** Sentinel tenant that Hibernate treats as "root" (no discriminator filter). */
    public static final UUID SYSTEM = new UUID(0L, 0L);

    private static final ThreadLocal<UUID> BOUND = new ThreadLocal<>();

    private TenantContext() {
    }

    /** The explicitly bound tenant, if any. */
    public static Optional<UUID> bound() {
        return Optional.ofNullable(BOUND.get());
    }

    /** Runs {@code work} with {@code orgId} bound, restoring the previous binding afterwards. */
    public static <T> T callInTenant(UUID orgId, Supplier<T> work) {
        Objects.requireNonNull(orgId, "orgId");
        UUID previous = BOUND.get();
        BOUND.set(orgId);
        try {
            return work.get();
        } finally {
            restore(previous);
        }
    }

    /** {@link #callInTenant} for work without a result. */
    public static void runInTenant(UUID orgId, Runnable work) {
        callInTenant(orgId, () -> {
            work.run();
            return null;
        });
    }

    /** Runs read-only cross-tenant {@code work}; callers must justify and audit its use. */
    public static <T> T callAsSystem(Supplier<T> work) {
        return callInTenant(SYSTEM, work);
    }

    private static void restore(UUID previous) {
        if (previous == null) {
            BOUND.remove();
        } else {
            BOUND.set(previous);
        }
    }
}
