package com.teampulse.identity.infrastructure.persistence;

import com.teampulse.identity.domain.importjob.EmployeeImportJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EmployeeImportJobRepository extends JpaRepository<EmployeeImportJob, UUID> {
}
