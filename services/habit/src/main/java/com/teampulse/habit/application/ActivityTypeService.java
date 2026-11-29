package com.teampulse.habit.application;

import com.teampulse.habit.domain.ActivityType;
import com.teampulse.habit.infrastructure.persistence.ActivityTypeRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * The curated activity catalog (P2.1). Readable by everyone (the SPA renders activity-type filters
 * from it); writable by WELLNESS_ADMIN only (checked at the API).
 */
@Service
@Transactional
public class ActivityTypeService {

    private static final Logger log = LoggerFactory.getLogger(ActivityTypeService.class);

    /** Defaults seeded for every new organization. SLEEP and MOOD are sensitive (rule P4). */
    private static final List<ActivityTypeView> DEFAULTS = List.of(
            new ActivityTypeView("STEPS", "Steps", "STEPS", new BigDecimal("50000"), new BigDecimal("100000"), false, true),
            new ActivityTypeView("WATER", "Water", "ML", new BigDecimal("2000"), new BigDecimal("8000"), false, true),
            new ActivityTypeView("WORKOUT", "Workout", "MINUTES", new BigDecimal("240"), new BigDecimal("480"), false, true),
            new ActivityTypeView("MEDITATION", "Meditation", "MINUTES", new BigDecimal("120"), new BigDecimal("240"), false, true),
            new ActivityTypeView("SLEEP", "Sleep", "MINUTES", new BigDecimal("960"), new BigDecimal("1440"), true, true),
            new ActivityTypeView("MOOD", "Mood check-in", "SCORE", new BigDecimal("10"), new BigDecimal("50"), true, true));

    private final ActivityTypeRepository types;
    private final OutboxWriter outbox;

    public ActivityTypeService(ActivityTypeRepository types, OutboxWriter outbox) {
        this.types = types;
        this.outbox = outbox;
    }

    @Transactional(readOnly = true)
    public List<ActivityTypeView> list(boolean includeInactive) {
        List<ActivityType> rows = includeInactive ? types.findAllByOrderByCodeAsc() : types.findByActiveTrueOrderByCodeAsc();
        return rows.stream().map(ActivityTypeView::of).toList();
    }

    /** Creates or replaces a catalog entry and publishes {@code ActivityTypeChanged}. */
    public ActivityTypeView upsert(String code, ActivityTypeView request) {
        ActivityType type = types.findByCode(code)
                .map(existing -> {
                    existing.update(request.name(), request.unit(), request.maxPerEvent(), request.maxPerDay(),
                            request.sensitive(), request.active());
                    return existing;
                })
                .orElseGet(() -> new ActivityType(code, request.name(), request.unit(), request.maxPerEvent(),
                        request.maxPerDay(), request.sensitive()));
        types.saveAndFlush(type);
        outbox.append(Snapshots.of(type));
        return ActivityTypeView.of(type);
    }

    /** Seeds the default catalog for a newly created organization (runs in that tenant). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void seedDefaults() {
        for (ActivityTypeView d : DEFAULTS) {
            if (!types.existsByCode(d.code())) {
                ActivityType type = types.save(new ActivityType(d.code(), d.name(), d.unit(), d.maxPerEvent(),
                        d.maxPerDay(), d.sensitive()));
                outbox.append(Snapshots.of(type));
            }
        }
        log.info("Seeded default activity catalog");
    }

    /** API representation of a catalog entry. */
    public record ActivityTypeView(String code, String name, String unit, BigDecimal maxPerEvent,
                                   BigDecimal maxPerDay, boolean sensitive, boolean active) {
        static ActivityTypeView of(ActivityType t) {
            return new ActivityTypeView(t.getCode(), t.getName(), t.getUnit(), t.getMaxPerEvent(), t.getMaxPerDay(),
                    t.isSensitive(), t.isActive());
        }
    }
}
