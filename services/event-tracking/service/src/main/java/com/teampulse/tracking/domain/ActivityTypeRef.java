package com.teampulse.tracking.domain;

import com.teampulse.events.HabitEvents.ActivityTypeChanged;
import com.teampulse.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/** Local projection of the activity catalog (from {@code ActivityTypeChanged}). */
@Entity
@Table(name = "activity_type_ref")
public class ActivityTypeRef extends BaseEntity {

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "unit", nullable = false, length = 20)
    private String unit;

    @Column(name = "sensitive", nullable = false)
    private boolean sensitive;

    @Column(name = "max_per_event", nullable = false)
    private BigDecimal maxPerEvent;

    @Column(name = "max_per_day", nullable = false)
    private BigDecimal maxPerDay;

    @Column(name = "active", nullable = false)
    private boolean active;

    protected ActivityTypeRef() {
        // for JPA
    }

    public static ActivityTypeRef from(ActivityTypeChanged event) {
        ActivityTypeRef ref = new ActivityTypeRef(event);
        ref.apply(event);
        return ref;
    }

    private ActivityTypeRef(ActivityTypeChanged event) {
        // Own id, not event.aggregateId(): that is derived from the code alone, so it is the same in every
        // organisation and the second organisation's catalog would collide on the primary key. Rows are found by
        // (org_id, code), which is unique per organisation.
        super();
        this.code = event.code();
    }

    /** Catalog changes are full replacements; the latest event wins. */
    public void apply(ActivityTypeChanged event) {
        this.unit = event.unit();
        this.sensitive = event.sensitive();
        this.maxPerEvent = event.maxPerEvent();
        this.maxPerDay = event.maxPerDay();
        this.active = event.active();
    }

    public String getCode() { return code; }
    public String getUnit() { return unit; }
    public boolean isSensitive() { return sensitive; }
    public BigDecimal getMaxPerEvent() { return maxPerEvent; }
    public BigDecimal getMaxPerDay() { return maxPerDay; }
    public boolean isActive() { return active; }
}
