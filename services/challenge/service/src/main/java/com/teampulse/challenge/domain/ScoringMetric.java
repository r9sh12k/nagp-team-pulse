package com.teampulse.challenge.domain;

/** How activities turn into points (ADR-020). */
public enum ScoringMetric {
    /** Points = quantity (e.g. steps). */
    SUM_QUANTITY,
    /** One point per day with at least one qualifying activity. */
    ACTIVE_DAYS,
    /** One point per qualifying activity. */
    COUNT_EVENTS
}
