package com.teampulse.events;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Helpers for materialized org paths of the form {@code /{orgId}/{buId}/{accountId}/{projectId}}
 * (Backend.md §4.1, invariant I3). Shared by services and Lambdas so path semantics never diverge.
 */
public final class OrgPaths {

    private static final String SEPARATOR = "/";

    private OrgPaths() {
    }

    /** Builds a child path from its parent path and the child's id. */
    public static String child(String parentPath, UUID childId) {
        return (parentPath == null ? "" : parentPath) + SEPARATOR + childId;
    }

    /**
     * {@code true} when {@code candidate} equals {@code ancestor} or lies below it. The match is on a
     * segment boundary, so {@code /a/b} does not cover {@code /a/bc}.
     */
    public static boolean isSameOrDescendant(String candidate, String ancestor) {
        if (candidate == null || ancestor == null) {
            return false;
        }
        return candidate.equals(ancestor) || candidate.startsWith(ancestor + SEPARATOR);
    }

    /** Node ids along the path, root (organization) first. */
    public static List<UUID> nodeIds(String path) {
        List<UUID> ids = new ArrayList<>();
        if (path == null || path.isBlank()) {
            return ids;
        }
        for (String segment : path.split(SEPARATOR)) {
            if (!segment.isEmpty()) {
                ids.add(UUID.fromString(segment));
            }
        }
        return ids;
    }

    /** The last node id of a path (the node itself). */
    public static UUID leaf(String path) {
        List<UUID> ids = nodeIds(path);
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("Empty org path");
        }
        return ids.getLast();
    }

    /**
     * Rewrites {@code path} after the subtree rooted at {@code oldPrefix} moved to {@code newPrefix}.
     * Paths outside the moved subtree are returned unchanged.
     */
    public static String rebase(String path, String oldPrefix, String newPrefix) {
        if (!isSameOrDescendant(path, oldPrefix)) {
            return path;
        }
        return newPrefix + path.substring(oldPrefix.length());
    }
}
