package com.teampulse.identity.application.org;

import com.teampulse.identity.domain.org.Account;
import com.teampulse.identity.domain.org.BusinessUnit;
import com.teampulse.identity.domain.org.OrgNode;
import com.teampulse.identity.domain.org.Project;
import com.teampulse.security.NodeType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * API view of a hierarchy node. Level-specific attributes are {@code null} for other levels.
 *
 * @param version entity version, returned as the ETag for {@code If-Match}
 */
public record OrgNodeView(UUID id, NodeType nodeType, UUID parentId, String code, String name, String path,
                          String status, long version, String costCentre, String clientName,
                          LocalDate startDate, LocalDate endDate) {

    public static OrgNodeView of(OrgNode node) {
        String costCentre = node instanceof BusinessUnit bu ? bu.getCostCentre() : null;
        String clientName = node instanceof Account account ? account.getClientName() : null;
        LocalDate start = node instanceof Project project ? project.getStartDate() : null;
        LocalDate end = node instanceof Project project ? project.getEndDate() : null;
        return new OrgNodeView(node.getId(), node.nodeType(), node.getParentId(), node.getCode(), node.getName(),
                node.getPath(), node.getStatus().name(), node.getVersion(), costCentre, clientName, start, end);
    }
}
