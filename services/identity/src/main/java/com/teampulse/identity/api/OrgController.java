package com.teampulse.identity.api;

import com.teampulse.identity.application.org.OrgCommands;
import com.teampulse.identity.application.org.OrgHierarchyService;
import com.teampulse.identity.application.org.OrgNodeView;
import com.teampulse.identity.application.org.OrgTreeNode;
import com.teampulse.security.NodeType;
import com.teampulse.web.etag.ETags;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Hierarchy API (Backend.md §8.2): browsing for every authenticated employee, mutations for ORG_ADMIN
 * (checked against the target node inside the service, so a grant at one Org cannot touch another).
 */
@RestController
@RequestMapping("/api/v1/org")
public class OrgController {

    private static final String ORG_MANAGE = "@authz.canAnywhere(T(com.teampulse.security.Permission).ORG_MANAGE)";

    private final OrgHierarchyService hierarchy;

    public OrgController(OrgHierarchyService hierarchy) {
        this.hierarchy = hierarchy;
    }

    @GetMapping("/tree")
    public OrgTreeNode tree(@RequestParam(required = false) UUID rootId, @RequestParam(required = false) Integer depth) {
        return hierarchy.tree(rootId, depth);
    }

    @GetMapping("/nodes/{id}")
    public ResponseEntity<OrgNodeView> get(@PathVariable UUID id) {
        return withEtag(HttpStatus.OK, hierarchy.getNode(id));
    }

    @PostMapping("/nodes")
    @PreAuthorize(ORG_MANAGE)
    public ResponseEntity<OrgNodeView> create(@Valid @RequestBody CreateNodeRequest request) {
        OrgNodeView created = hierarchy.createNode(new OrgCommands.CreateNode(request.nodeType(), request.parentId(),
                request.code(), request.name(), request.costCentre(), request.clientName(), request.startDate(),
                request.endDate()));
        return withEtag(HttpStatus.CREATED, created);
    }

    @PatchMapping("/nodes/{id}")
    @PreAuthorize(ORG_MANAGE)
    public ResponseEntity<OrgNodeView> update(@PathVariable UUID id,
                                              @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                              @Valid @RequestBody UpdateNodeRequest request) {
        OrgNodeView updated = hierarchy.updateNode(id, ETags.requireVersion(ifMatch), new OrgCommands.UpdateNode(
                request.name(), request.costCentre(), request.clientName(), request.startDate(), request.endDate()));
        return withEtag(HttpStatus.OK, updated);
    }

    @PostMapping("/nodes/{id}/move")
    @PreAuthorize(ORG_MANAGE)
    public ResponseEntity<OrgNodeView> move(@PathVariable UUID id,
                                            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
                                            @Valid @RequestBody MoveNodeRequest request) {
        return withEtag(HttpStatus.OK, hierarchy.moveNode(id, ETags.requireVersion(ifMatch), request.newParentId()));
    }

    @PostMapping("/nodes/{id}/archive")
    @PreAuthorize(ORG_MANAGE)
    public ResponseEntity<OrgNodeView> archive(@PathVariable UUID id,
                                               @RequestParam(defaultValue = "false") boolean cascade) {
        return withEtag(HttpStatus.OK, hierarchy.archiveNode(id, cascade));
    }

    private static ResponseEntity<OrgNodeView> withEtag(HttpStatus status, OrgNodeView view) {
        return ResponseEntity.status(status).eTag(ETags.of(view.version())).body(view);
    }

    /** Create a BU, Account or Project. */
    public record CreateNodeRequest(
            @NotNull NodeType nodeType,
            @NotNull UUID parentId,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String code,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 40) String costCentre,
            @Size(max = 200) String clientName,
            LocalDate startDate,
            LocalDate endDate) {
    }

    /** Partial update of a node. */
    public record UpdateNodeRequest(@Size(min = 1, max = 200) String name, @Size(max = 40) String costCentre,
                                    @Size(max = 200) String clientName, LocalDate startDate, LocalDate endDate) {
    }

    public record MoveNodeRequest(@NotNull UUID newParentId) {
    }
}
