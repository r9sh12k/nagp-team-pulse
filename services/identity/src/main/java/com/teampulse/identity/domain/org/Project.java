package com.teampulse.identity.domain.org;

import com.teampulse.security.NodeType;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.PrimaryKeyJoinColumn;
import jakarta.persistence.Table;

import java.time.LocalDate;

/** A project (level 4) — the default "team" for challenges and team goals (ADR-003). */
@Entity
@Table(name = "project")
@DiscriminatorValue("PROJECT")
@PrimaryKeyJoinColumn(name = "id")
public class Project extends OrgNode {

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    protected Project() {
        // for JPA
    }

    public Project(OrgNode account, String code, String name, LocalDate startDate, LocalDate endDate) {
        super(account, code, name, NodeType.PROJECT);
        changeDates(startDate, endDate);
    }

    @Override
    public NodeType nodeType() {
        return NodeType.PROJECT;
    }

    public final void changeDates(LocalDate newStart, LocalDate newEnd) {
        if (newStart != null && newEnd != null && newEnd.isBefore(newStart)) {
            throw new InvalidRequestException("endDate", "endDate must not be before startDate");
        }
        this.startDate = newStart;
        this.endDate = newEnd;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }
}
