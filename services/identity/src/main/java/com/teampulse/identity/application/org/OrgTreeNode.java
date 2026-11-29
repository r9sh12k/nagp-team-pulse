package com.teampulse.identity.application.org;

import com.teampulse.security.NodeType;

import java.util.List;
import java.util.UUID;

/** A node of the hierarchy tree returned by {@code GET /api/v1/org/tree}. */
public record OrgTreeNode(UUID id, NodeType nodeType, String code, String name, String status,
                          List<OrgTreeNode> children) {
}
