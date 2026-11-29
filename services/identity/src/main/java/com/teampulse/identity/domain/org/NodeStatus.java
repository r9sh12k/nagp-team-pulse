package com.teampulse.identity.domain.org;

/** Lifecycle of an organization node. Archived nodes are kept for history but accept no changes. */
public enum NodeStatus {
    ACTIVE,
    ARCHIVED
}
