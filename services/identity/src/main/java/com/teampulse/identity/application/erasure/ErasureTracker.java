package com.teampulse.identity.application.erasure;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks the erasure saga (ADR-030, Backend.md §9.7): {@code EmployeeOffboarded} starts a request,
 * every service confirms with {@code ErasureCompleted}, and requests not fully confirmed within 30 days
 * raise the {@code erasure_overdue_requests} metric (alarmed in CloudWatch).
 */
@Service
public class ErasureTracker {

    private static final Logger log = LoggerFactory.getLogger(ErasureTracker.class);

    private final JdbcClient jdbc;
    private final List<String> expectedServices;
    private final AtomicLong overdue = new AtomicLong();

    public ErasureTracker(JdbcClient jdbc, MeterRegistry meters,
                          @Value("${teampulse.erasure.expected-services}") List<String> expectedServices) {
        this.jdbc = jdbc;
        this.expectedServices = List.copyOf(expectedServices);
        Gauge.builder("erasure_overdue_requests", overdue, AtomicLong::get).register(meters);
    }

    /** Opens an erasure request in the offboarding transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void start(UUID employeeId, UUID orgId) {
        jdbc.sql("""
                        INSERT INTO erasure_request (employee_id, org_id) VALUES (:employee, :org)
                        ON CONFLICT (employee_id) DO NOTHING""")
                .param("employee", employeeId).param("org", orgId).update();
    }

    /** Records one service's confirmation; completes the request when every expected service confirmed. */
    @Transactional
    public void confirm(UUID employeeId, String service) {
        int known = jdbc.sql("SELECT count(*) FROM erasure_request WHERE employee_id = :employee")
                .param("employee", employeeId).query(Integer.class).single();
        if (known == 0) {
            log.warn("Erasure confirmation from {} for an unknown request; ignoring", service);
            return;
        }
        jdbc.sql("""
                        INSERT INTO erasure_confirmation (employee_id, service) VALUES (:employee, :service)
                        ON CONFLICT DO NOTHING""")
                .param("employee", employeeId).param("service", service).update();
        int confirmed = jdbc.sql("""
                        SELECT count(*) FROM erasure_confirmation
                        WHERE employee_id = :employee AND service IN (:services)""")
                .param("employee", employeeId).param("services", expectedServices)
                .query(Integer.class).single();
        if (confirmed >= expectedServices.size()) {
            jdbc.sql("UPDATE erasure_request SET completed_at = now() WHERE employee_id = :employee AND completed_at IS NULL")
                    .param("employee", employeeId).update();
            log.info("Erasure completed by all {} services", expectedServices.size());
        }
    }

    /** Refreshes the overdue gauge hourly. */
    @Scheduled(cron = "${teampulse.erasure.check-cron:0 0 * * * *}")
    public void refreshOverdue() {
        long count = jdbc.sql("""
                        SELECT count(*) FROM erasure_request
                        WHERE completed_at IS NULL AND requested_at < now() - interval '30 days'""")
                .query(Long.class).single();
        overdue.set(count);
        if (count > 0) {
            log.error("{} erasure requests are overdue (> 30 days)", count);
        }
    }
}
