package com.teampulse.identity.application.org;

import com.teampulse.security.NodeType;

import java.time.LocalDate;
import java.util.UUID;

/** Commands accepted by {@link OrgHierarchyService}. Validation of shape happens at the API layer. */
public final class OrgCommands {

    private OrgCommands() {
    }

    /** Create a BU, Account or Project under {@code parentId}. */
    public record CreateNode(NodeType nodeType, UUID parentId, String code, String name, String costCentre,
                             String clientName, LocalDate startDate, LocalDate endDate) {
    }

    /** Partial update; {@code null} fields are left unchanged. */
    public record UpdateNode(String name, String costCentre, String clientName, LocalDate startDate,
                             LocalDate endDate) {
    }
}
