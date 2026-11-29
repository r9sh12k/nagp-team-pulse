package com.teampulse.security;

import com.teampulse.events.OrgPaths;

import java.util.Objects;

/**
 * An access role granted at a node, serialized in tokens as {@code ROLE:/path} (Backend.md §4.4).
 *
 * @param role the granted role
 * @param path materialized path of the scope node at token-issue time
 */
public record Grant(Role role, String path) {

    private static final char SEPARATOR = ':';

    public Grant {
        Objects.requireNonNull(role, "role");
        if (path == null || !path.startsWith("/")) {
            throw new IllegalArgumentException("Grant path must be an absolute org path");
        }
    }

    /**
     * Parses the token representation {@code ROLE:/path}.
     *
     * @throws IllegalArgumentException if the value is malformed or names an unknown role
     */
    public static Grant parse(String value) {
        int idx = value == null ? -1 : value.indexOf(SEPARATOR);
        if (idx <= 0) {
            throw new IllegalArgumentException("Malformed grant: " + value);
        }
        return new Grant(Role.valueOf(value.substring(0, idx)), value.substring(idx + 1));
    }

    /** Token representation {@code ROLE:/path}. */
    public String asClaim() {
        return role.name() + SEPARATOR + path;
    }

    /** A grant covers its own node and every descendant (segment-boundary prefix match). */
    public boolean covers(String targetPath) {
        return OrgPaths.isSameOrDescendant(targetPath, path);
    }

    /** {@code true} if this grant's role includes {@code permission}. */
    public boolean permits(Permission permission) {
        return RolePermissions.permits(role, permission);
    }
}
