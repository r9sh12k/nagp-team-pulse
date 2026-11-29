package com.teampulse.persistence;

import com.teampulse.events.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.TenantId;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Superclass of every JPA entity (Backend.md §10.1, ADR-007, ADR-012):
 * <ul>
 *   <li>{@code id} — UUIDv7 assigned in the application at construction, so it is known before flush
 *       and can be used as an event aggregate id.</li>
 *   <li>{@code org_id} — tenant discriminator filled and filtered by Hibernate ({@link TenantId}).</li>
 *   <li>{@code version} — optimistic locking; exposed to clients as the ETag.</li>
 *   <li>{@code created_at}/{@code updated_at} — audit timestamps.</li>
 * </ul>
 * Equality is identity-based on {@code id}, which is stable for the entity's whole lifetime.
 */
@MappedSuperclass
public abstract class BaseEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @TenantId
    @Column(name = "org_id", nullable = false, updatable = false)
    private UUID orgId;

    /** {@code null} until first persisted; Spring Data uses that to decide persist vs. merge. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BaseEntity() {
        this.id = UuidV7.next();
    }

    /** For entities whose id is dictated externally (e.g. projections keyed by another service's id). */
    protected BaseEntity(UUID id) {
        this.id = id;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrgId() {
        return orgId;
    }

    /** Current version; {@code 0} for an entity that has not been flushed yet. */
    public long getVersion() {
        return version == null ? 0L : version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof BaseEntity that && getClass() == that.getClass() && id.equals(that.id);
    }

    @Override
    public final int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        // Never include business fields: entities may hold personal data that must not reach logs.
        return getClass().getSimpleName() + "[id=" + id + ", version=" + version + "]";
    }
}
