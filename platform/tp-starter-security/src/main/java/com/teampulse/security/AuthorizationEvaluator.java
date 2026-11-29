package com.teampulse.security;

import com.teampulse.web.error.ApiExceptions.ForbiddenOperationException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Optional;
import java.util.UUID;

/**
 * Scoped-RBAC evaluator, registered as bean {@code authz} so controllers can write
 * {@code @PreAuthorize("@authz.can(T(com.teampulse.security.Permission).INSIGHT_VIEW_AGGREGATES, #nodeId)")}
 * (Backend.md §4.5). Use the {@code require*} methods in application services when the denial must be
 * a specific status:
 * <ul>
 *   <li>{@link #requireOrNotFound}: the caller must not learn the node exists (insights, P1/P2).</li>
 *   <li>{@link #requireOrForbidden}: known-but-forbidden administrative operations (challenge creation).</li>
 * </ul>
 */
public class AuthorizationEvaluator {

    private final ObjectProvider<NodeDirectory> nodeDirectory;

    public AuthorizationEvaluator(ObjectProvider<NodeDirectory> nodeDirectory) {
        this.nodeDirectory = nodeDirectory;
    }

    /** {@code true} if the current employee holds {@code permission} on the node's current path. */
    public boolean can(Permission permission, UUID nodeId) {
        Optional<TeamPulsePrincipal> principal = CurrentUser.find();
        Optional<String> path = resolve(nodeId);
        return principal.isPresent() && path.isPresent() && principal.get().hasPermissionOn(permission, path.get());
    }

    /** {@code true} if the current employee holds {@code permission} at any node. */
    public boolean canAnywhere(Permission permission) {
        return CurrentUser.find().map(p -> p.hasPermissionAnywhere(permission)).orElse(false);
    }

    /**
     * Requires {@code permission} on the node and returns its current path.
     *
     * @throws ResourceNotFoundException if the node is unknown <em>or</em> outside the caller's grants
     */
    public String requireOrNotFound(Permission permission, UUID nodeId) {
        String path = resolve(nodeId).orElseThrow(() -> ResourceNotFoundException.of("Node", nodeId));
        if (!CurrentUser.require().hasPermissionOn(permission, path)) {
            throw ResourceNotFoundException.of("Node", nodeId);
        }
        return path;
    }

    /**
     * Requires {@code permission} on the node and returns its current path.
     *
     * @throws ResourceNotFoundException   if the node is unknown
     * @throws ForbiddenOperationException if the node exists but is outside the caller's grants
     */
    public String requireOrForbidden(Permission permission, UUID nodeId) {
        String path = resolve(nodeId).orElseThrow(() -> ResourceNotFoundException.of("Node", nodeId));
        if (!CurrentUser.require().hasPermissionOn(permission, path)) {
            throw new ForbiddenOperationException("Missing permission " + permission + " on node " + nodeId);
        }
        return path;
    }

    private Optional<String> resolve(UUID nodeId) {
        if (nodeId == null) {
            return Optional.empty();
        }
        NodeDirectory directory = nodeDirectory.getIfAvailable();
        if (directory == null) {
            throw new IllegalStateException("No NodeDirectory bean: the service must project org nodes to check scopes");
        }
        return directory.currentPath(nodeId);
    }
}
