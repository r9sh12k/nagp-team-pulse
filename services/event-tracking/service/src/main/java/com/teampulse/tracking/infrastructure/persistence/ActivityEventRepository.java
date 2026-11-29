package com.teampulse.tracking.infrastructure.persistence;

import com.teampulse.tracking.domain.ActivityEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface ActivityEventRepository extends JpaRepository<ActivityEvent, UUID>,
        JpaSpecificationExecutor<ActivityEvent> {

    /** Owner-scoped lookup: another employee's activity is reported as missing (rule P1). */
    Optional<ActivityEvent> findByIdAndEmployeeId(UUID id, UUID employeeId);

    /** Total already logged for the daily bound; partition pruning applies through {@code localDate}. */
    @Query("""
            select coalesce(sum(a.quantity), 0) from ActivityEvent a
            where a.employeeId = :employeeId and a.activityType = :type and a.localDate = :day
              and a.status = com.teampulse.tracking.domain.ActivityStatus.COMPLETED""")
    BigDecimal sumForDay(@Param("employeeId") UUID employeeId, @Param("type") String activityType,
                         @Param("day") LocalDate day);

    @Modifying
    @Query("delete from ActivityEvent a where a.employeeId = :employeeId")
    int deleteByEmployee(@Param("employeeId") UUID employeeId);
}
