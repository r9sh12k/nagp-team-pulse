package com.teampulse.identity.api;

import com.teampulse.identity.application.org.OrgHierarchyService;
import com.teampulse.identity.application.org.OrgNodeView;
import com.teampulse.persistence.tenant.TenantContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Internal node lookup for other services (e.g. projection repair). Never routed by the BFF; requires a
 * client-credentials token with {@code internal:org.read}. The tenant comes from {@code X-Org-Id},
 * which only internal clients can send.
 */
@RestController
@RequestMapping("/internal/v1/org")
public class InternalOrgController {

    public static final String ORG_HEADER = "X-Org-Id";

    private final OrgHierarchyService hierarchy;

    public InternalOrgController(OrgHierarchyService hierarchy) {
        this.hierarchy = hierarchy;
    }

    @GetMapping("/nodes/{id}")
    @PreAuthorize("hasAuthority('SCOPE_internal:org.read')")
    public OrgNodeView node(@PathVariable UUID id, @RequestHeader(ORG_HEADER) UUID orgId) {
        return TenantContext.callInTenant(orgId, () -> hierarchy.getNode(id));
    }
}
