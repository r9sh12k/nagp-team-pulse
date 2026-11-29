package com.teampulse.tracking.domain;

/** Where an activity came from; {@code INTEGRATION} is reserved for wearables (assumption A8). */
public enum ActivitySource {
    MANUAL,
    INTEGRATION
}
