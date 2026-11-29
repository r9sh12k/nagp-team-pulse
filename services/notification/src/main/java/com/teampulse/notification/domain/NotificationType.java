package com.teampulse.notification.domain;

/** Kinds of notifications; employees can opt out of email per type (ADR-022). */
public enum NotificationType {
    REMINDER,
    STREAK_MILESTONE,
    BADGE_AWARDED,
    CHALLENGE_PUBLISHED,
    CHALLENGE_PROGRESS,
    CHALLENGE_COMPLETED
}
