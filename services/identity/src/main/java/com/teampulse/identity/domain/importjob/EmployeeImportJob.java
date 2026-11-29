package com.teampulse.identity.domain.importjob;

import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * An asynchronous HRIS CSV import (P1.2). The uploaded content is kept only until the job finishes,
 * then cleared (data minimisation); the row-level error report is kept for the admin.
 */
@Entity
@Table(name = "employee_import_job")
public class EmployeeImportJob extends BaseEntity {

    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private ImportStatus status = ImportStatus.PENDING;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(name = "imported_rows", nullable = false)
    private int importedRows;

    @Column(name = "failed_rows", nullable = false)
    private int failedRows;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "errors")
    private String errorsJson;

    @Column(name = "csv_content")
    private String csvContent;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected EmployeeImportJob() {
        // for JPA
    }

    public EmployeeImportJob(UUID requestedBy, String csvContent) {
        this.requestedBy = requestedBy;
        this.csvContent = csvContent;
    }

    public void start() {
        this.status = ImportStatus.RUNNING;
    }

    /** Records the outcome and drops the uploaded content. */
    public void complete(int total, int imported, int failed, String errorsJson, Instant now) {
        this.status = ImportStatus.COMPLETED;
        this.totalRows = total;
        this.importedRows = imported;
        this.failedRows = failed;
        this.errorsJson = errorsJson;
        this.finishedAt = now;
        this.csvContent = null;
    }

    /** Marks a job that could not be processed at all (e.g. unreadable header). */
    public void fail(String errorsJson, Instant now) {
        this.status = ImportStatus.FAILED;
        this.errorsJson = errorsJson;
        this.finishedAt = now;
        this.csvContent = null;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public ImportStatus getStatus() {
        return status;
    }

    public int getTotalRows() {
        return totalRows;
    }

    public int getImportedRows() {
        return importedRows;
    }

    public int getFailedRows() {
        return failedRows;
    }

    public String getErrorsJson() {
        return errorsJson;
    }

    public String getCsvContent() {
        return csvContent;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
