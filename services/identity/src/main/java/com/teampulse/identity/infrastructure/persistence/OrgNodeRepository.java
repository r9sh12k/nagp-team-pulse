package com.teampulse.identity.infrastructure.persistence;

import com.teampulse.identity.domain.org.NodeStatus;
import com.teampulse.identity.domain.org.OrgNode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Organization nodes (all levels, polymorphic through JOINED inheritance). */
public interface OrgNodeRepository extends JpaRepository<OrgNode, UUID> {

    Optional<OrgNode> findByIdAndStatus(UUID id, NodeStatus status);

    /** The node and its whole subtree (segment-boundary prefix match on the indexed path). */
    @Query("""
            select n from OrgNode n
            where n.path = :path or n.path like concat(:path, '/%')
            order by n.path""")
    List<OrgNode> findSubtree(@Param("path") String path);

    @Query("""
            select count(n) > 0 from OrgNode n
            where n.status = com.teampulse.identity.domain.org.NodeStatus.ACTIVE
              and n.path like concat(:path, '/%')""")
    boolean hasActiveDescendants(@Param("path") String path);

    /** {@code true} once any organization exists (bootstrap guard, evaluated in the system context). */
    @Query("select count(n) > 0 from OrgNode n where n.parentId is null")
    boolean anyOrganizationExists();

    /**
     * Rewrites the paths of all strict descendants after their ancestor moved (ADR-002). Native SQL is not
     * tenant-filtered by Hibernate, so the tenant is passed explicitly.
     *
     * @return number of rewritten descendants
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE org_node
               SET path = :newPrefix || substring(path from char_length(:oldPrefix) + 1),
                   version = version + 1,
                   updated_at = now()
             WHERE org_id = :orgId
               AND path LIKE :oldPrefix || '/%'""", nativeQuery = true)
    int rebaseSubtree(@Param("orgId") UUID orgId, @Param("oldPrefix") String oldPrefix,
                      @Param("newPrefix") String newPrefix);
}
