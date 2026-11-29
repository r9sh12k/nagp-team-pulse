package com.teampulse.identity.infrastructure.persistence;

import com.teampulse.identity.domain.employee.NodeMembership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface NodeMembershipRepository extends JpaRepository<NodeMembership, UUID> {

    /** The employee's home membership (at most one, invariant I5). */
    @Query("select m from NodeMembership m where m.employeeId = :employeeId and m.primary = true and m.validTo is null")
    Optional<NodeMembership> findActivePrimary(@Param("employeeId") UUID employeeId);

    /** {@code true} if any employee is currently homed in the node or its subtree (invariant I4). */
    @Query("""
            select count(m) > 0 from NodeMembership m, OrgNode n
            where m.nodeId = n.id and m.validTo is null
              and (n.path = :path or n.path like concat(:path, '/%'))""")
    boolean hasActiveMembersInSubtree(@Param("path") String path);
}
