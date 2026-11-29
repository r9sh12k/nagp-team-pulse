package com.teampulse.identity.application.importing;

import com.teampulse.events.IdentityEvents.EmployeeOnboarded;
import com.teampulse.events.IdentityEvents.EmployeeUpdated;
import com.teampulse.identity.application.audit.AuditTrail;
import com.teampulse.identity.application.employee.HomeNodeResolver;
import com.teampulse.identity.domain.employee.Employee;
import com.teampulse.identity.domain.employee.NodeMembership;
import com.teampulse.identity.domain.importjob.EmployeeImportJob;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.identity.infrastructure.persistence.EmployeeImportJobRepository;
import com.teampulse.identity.infrastructure.persistence.EmployeeRepository;
import com.teampulse.identity.infrastructure.persistence.NodeMembershipRepository;
import com.teampulse.identity.infrastructure.persistence.OrgNodeRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.tenant.TenantContext;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.events.IdentityEvents.EmployeeProfile;
import com.teampulse.web.error.ApiException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Asynchronous HRIS CSV import (P1.2): validate → upsert by {@code employee_no} → row-level report.
 *
 * <ul>
 *   <li>Each row commits in its own transaction, so one bad row never aborts the valid ones.</li>
 *   <li>Upserts are idempotent: importing the same file twice creates no duplicates.</li>
 *   <li>Expected header: {@code employee_no,email,display_name,timezone,home_node_id,project_role}.</li>
 * </ul>
 */
@Service
public class EmployeeImportService {

    static final List<String> HEADER = List.of("employee_no", "email", "display_name", "timezone", "home_node_id",
            "project_role");
    private static final int MAX_REPORTED_ERRORS = 500;
    private static final Logger log = LoggerFactory.getLogger(EmployeeImportService.class);

    private final EmployeeImportJobRepository jobs;
    private final EmployeeRepository employees;
    private final NodeMembershipRepository memberships;
    private final OrgNodeRepository nodes;
    private final HomeNodeResolver homes;
    private final OutboxWriter outbox;
    private final AuditTrail audit;
    private final TaskExecutor executor;
    private final TransactionTemplate rowTx;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public EmployeeImportService(EmployeeImportJobRepository jobs, EmployeeRepository employees,
                                 NodeMembershipRepository memberships, OrgNodeRepository nodes, HomeNodeResolver homes,
                                 OutboxWriter outbox, AuditTrail audit, TaskExecutor applicationTaskExecutor,
                                 PlatformTransactionManager txManager, JsonMapper jsonMapper, Clock clock) {
        this.jobs = jobs;
        this.employees = employees;
        this.memberships = memberships;
        this.nodes = nodes;
        this.homes = homes;
        this.outbox = outbox;
        this.audit = audit;
        this.executor = applicationTaskExecutor;
        this.rowTx = new TransactionTemplate(txManager);
        this.rowTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /** Accepts a file; processing starts after the job row is committed. */
    @Transactional
    public ImportJobView submit(String csv) {
        if (csv == null || csv.isBlank()) {
            throw new InvalidRequestException("file", "The uploaded file is empty");
        }
        TeamPulsePrincipal requester = CurrentUser.require();
        EmployeeImportJob job = jobs.save(new EmployeeImportJob(requester.employeeId(), csv));
        UUID jobId = job.getId();
        UUID orgId = requester.orgId();

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                executor.execute(() -> TenantContext.runInTenant(orgId, () -> process(jobId)));
            }
        });
        return ImportJobView.of(job);
    }

    @Transactional(readOnly = true)
    public ImportJobView get(UUID jobId) {
        return jobs.findById(jobId).map(ImportJobView::of)
                .orElseThrow(() -> ResourceNotFoundException.of("EmployeeImportJob", jobId));
    }

    /** Runs the import; package-private for tests. */
    void process(UUID jobId) {
        EmployeeImportJob job = rowTx.execute(status -> {
            EmployeeImportJob j = jobs.findById(jobId).orElseThrow();
            j.start();
            return j;
        });
        if (job == null) {
            return;
        }
        try {
            List<List<String>> rows = CsvParser.parse(job.getCsvContent());
            if (rows.isEmpty() || !rows.getFirst().equals(HEADER)) {
                finishFailed(jobId, List.of(new RowError(1, "Header must be " + String.join(",", HEADER))));
                return;
            }
            List<RowError> errors = new ArrayList<>();
            int imported = 0;
            for (int i = 1; i < rows.size(); i++) {
                int line = i + 1;
                try {
                    List<String> row = rows.get(i);
                    rowTx.executeWithoutResult(status -> upsert(row, job.getRequestedBy()));
                    imported++;
                } catch (ApiException | IllegalArgumentException ex) {
                    if (errors.size() < MAX_REPORTED_ERRORS) {
                        errors.add(new RowError(line, ex.getMessage()));
                    }
                } catch (RuntimeException ex) {
                    log.warn("Import job {} line {} failed unexpectedly", jobId, line, ex);
                    errors.add(new RowError(line, "Unexpected error; see service logs"));
                }
            }
            int total = rows.size() - 1;
            int succeeded = imported;
            int failed = total - succeeded;
            rowTx.executeWithoutResult(status -> jobs.findById(jobId).orElseThrow()
                    .complete(total, succeeded, failed, jsonMapper.writeValueAsString(errors), clock.instant()));
            log.info("Import job {} finished: {} imported, {} failed", jobId, succeeded, failed);
        } catch (RuntimeException ex) {
            log.error("Import job {} failed", jobId, ex);
            finishFailed(jobId, List.of(new RowError(0, "The file could not be processed: " + ex.getMessage())));
        }
    }

    private void upsert(List<String> row, UUID actor) {
        if (row.size() != HEADER.size()) {
            throw new InvalidRequestException(null, "Expected " + HEADER.size() + " columns but found " + row.size());
        }
        String employeeNo = row.get(0);
        Optional<Employee> existing = employees.findByEmployeeNo(employeeNo);
        Employee employee = existing.orElseGet(() -> new Employee(employeeNo, row.get(1), row.get(2), row.get(3)));
        if (existing.isPresent()) {
            employee.updateProfile(row.get(1), row.get(2), row.get(3));
        }
        employees.saveAndFlush(employee);

        String homePath = applyHome(employee.getId(), row.get(4), row.get(5));
        EmployeeProfile profile = new EmployeeProfile(employee.getId(), employee.getEmployeeNo(), employee.getEmail(),
                employee.getDisplayName(), employee.getTimezone(), homePath);
        outbox.append(existing.isPresent() ? new EmployeeUpdated(profile) : new EmployeeOnboarded(profile));
        audit.recordAs(actor, existing.isPresent() ? "EMPLOYEE_IMPORTED_UPDATE" : "EMPLOYEE_IMPORTED_CREATE",
                "EMPLOYEE", employee.getId(), Map.of("employeeNo", employeeNo));
    }

    /** Sets the home node when it differs from the current one; returns the resulting home path. */
    private String applyHome(UUID employeeId, String rawNodeId, String projectRole) {
        if (rawNodeId == null || rawNodeId.isBlank()) {
            return homes.homePathOf(employeeId);
        }
        UUID nodeId = UUID.fromString(rawNodeId);
        OrgNode node = nodes.findById(nodeId).filter(OrgNode::isActive)
                .orElseThrow(() -> new InvalidRequestException("home_node_id", "Unknown or archived node " + nodeId));
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Optional<NodeMembership> current = memberships.findActivePrimary(employeeId);
        if (current.isPresent() && current.get().getNodeId().equals(nodeId)) {
            return node.getPath();
        }
        current.ifPresent(m -> {
            m.close(today.minusDays(1));
            memberships.saveAndFlush(m);
        });
        memberships.save(NodeMembership.primary(employeeId, nodeId, blankToNull(projectRole), today));
        return node.getPath();
    }

    private void finishFailed(UUID jobId, List<RowError> errors) {
        rowTx.executeWithoutResult(status -> jobs.findById(jobId).orElseThrow()
                .fail(jsonMapper.writeValueAsString(errors), clock.instant()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** One row-level error in the import report. */
    public record RowError(int line, String message) {
    }

    /** API view of an import job. */
    public record ImportJobView(UUID id, String status, int totalRows, int importedRows, int failedRows,
                                String errors) {
        static ImportJobView of(EmployeeImportJob job) {
            return new ImportJobView(job.getId(), job.getStatus().name(), job.getTotalRows(), job.getImportedRows(),
                    job.getFailedRows(), job.getErrorsJson());
        }
    }
}
