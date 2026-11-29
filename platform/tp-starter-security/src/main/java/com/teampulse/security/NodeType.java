package com.teampulse.security;

/** The four fixed hierarchy levels ORG → BU → ACCOUNT → PROJECT (invariant I1, ADR-002). */
public enum NodeType {
    ORG,
    BU,
    ACCOUNT,
    PROJECT;

    /** The level directly above this one, or {@code null} for {@link #ORG}. */
    public NodeType parentType() {
        return switch (this) {
            case ORG -> null;
            case BU -> ORG;
            case ACCOUNT -> BU;
            case PROJECT -> ACCOUNT;
        };
    }
}
