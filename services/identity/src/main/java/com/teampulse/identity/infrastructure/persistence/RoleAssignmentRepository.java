package com.teampulse.identity.infrastructure.persistence;

import com.teampulse.identity.domain.access.RoleAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.UUID;

public interface RoleAssignmentRepository extends JpaRepository<RoleAssignment, UUID>,
        JpaSpecificationExecutor<RoleAssignment> {

    List<RoleAssignment> findByEmployeeIdAndRevokedAtIsNull(UUID employeeId);
}
