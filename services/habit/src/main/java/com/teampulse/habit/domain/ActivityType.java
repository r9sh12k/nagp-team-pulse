package com.teampulse.habit.domain;

import com.teampulse.persistence.BaseEntity;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * A curated activity type (e.g. STEPS, WATER, MEDITATION) with its unit and plausibility bounds.
 * {@code sensitive} types never leave personal scope: they are excluded from every team aggregate and
 * cannot be used by team goals or challenges (privacy rule P4).
 */
@Entity
@Table(name = "activity_type")
public class ActivityType extends BaseEntity {

    @Column(name = "code", nullable = false, length = 40, updatable = false)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "unit", nullable = false, length = 20)
    private String unit;

    @Column(name = "max_per_event", nullable = false)
    private BigDecimal maxPerEvent;

    @Column(name = "max_per_day", nullable = false)
    private BigDecimal maxPerDay;

    @Column(name = "sensitive", nullable = false)
    private boolean sensitive;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected ActivityType() {
        // for JPA
    }

    public ActivityType(String code, String name, String unit, BigDecimal maxPerEvent, BigDecimal maxPerDay,
                        boolean sensitive) {
        if (code == null || !code.matches("[A-Z][A-Z0-9_]{1,39}")) {
            throw new InvalidRequestException("code", "code must be UPPER_SNAKE_CASE, 2-40 characters");
        }
        this.code = code;
        update(name, unit, maxPerEvent, maxPerDay, sensitive, true);
    }

    /** Replaces the catalog attributes; bounds must be positive and the daily bound ≥ the per-event bound. */
    public final void update(String newName, String newUnit, BigDecimal newMaxPerEvent, BigDecimal newMaxPerDay,
                             boolean newSensitive, boolean newActive) {
        if (newName == null || newName.isBlank()) {
            throw new InvalidRequestException("name", "name is required");
        }
        if (newUnit == null || !newUnit.matches("[A-Z_]{1,20}")) {
            throw new InvalidRequestException("unit", "unit must be UPPER_SNAKE_CASE");
        }
        if (newMaxPerEvent == null || newMaxPerEvent.signum() <= 0) {
            throw new InvalidRequestException("maxPerEvent", "maxPerEvent must be positive");
        }
        if (newMaxPerDay == null || newMaxPerDay.compareTo(newMaxPerEvent) < 0) {
            throw new InvalidRequestException("maxPerDay", "maxPerDay must be at least maxPerEvent");
        }
        this.name = newName.trim();
        this.unit = newUnit;
        this.maxPerEvent = newMaxPerEvent;
        this.maxPerDay = newMaxPerDay;
        this.sensitive = newSensitive;
        this.active = newActive;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getUnit() {
        return unit;
    }

    public BigDecimal getMaxPerEvent() {
        return maxPerEvent;
    }

    public BigDecimal getMaxPerDay() {
        return maxPerDay;
    }

    public boolean isSensitive() {
        return sensitive;
    }

    public boolean isActive() {
        return active;
    }
}
