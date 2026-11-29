package com.teampulse.identity.domain.access;

/** How a grant came to exist: assigned by an admin, or derived from a project role by a rule. */
public enum GrantSource {
    MANUAL,
    DERIVED
}
