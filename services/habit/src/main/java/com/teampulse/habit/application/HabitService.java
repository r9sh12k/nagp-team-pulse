package com.teampulse.habit.application;

import com.teampulse.events.HabitEvents.HabitArchived;
import com.teampulse.events.HabitEvents.HabitCreated;
import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.events.HabitEvents.HabitUpdated;
import com.teampulse.habit.domain.ActivityType;
import com.teampulse.habit.domain.Habit;
import com.teampulse.habit.domain.HabitPeriod;
import com.teampulse.habit.domain.HabitStatus;
import com.teampulse.habit.infrastructure.persistence.ActivityTypeRepository;
import com.teampulse.habit.infrastructure.persistence.HabitRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.persistence.KeysetPaging;
import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.ResourceNotFoundException;
import com.teampulse.web.etag.ETags;
import com.teampulse.web.filter.DateRange;
import com.teampulse.web.filter.TextQuery;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Private habits (P2.2, P2.4). The owner always comes from the token; there is no way to address
 * another employee's habit (rule P1).
 */
@Service
@Transactional
public class HabitService {

    private final HabitRepository habits;
    private final ActivityTypeRepository types;
    private final OutboxWriter outbox;

    public HabitService(HabitRepository habits, ActivityTypeRepository types, OutboxWriter outbox) {
        this.habits = habits;
        this.types = types;
        this.outbox = outbox;
    }

    public HabitView create(HabitCommand cmd) {
        TeamPulsePrincipal me = CurrentUser.require();
        ActivityType type = requireType(cmd.activityType());
        Habit habit = new Habit(me.employeeId(), cmd.name(), type, cmd.targetValue(), cmd.period(), cmd.scheduleDays(),
                cmd.reminderTime(), me.timezone().getId());
        habits.saveAndFlush(habit);
        outbox.append(new HabitCreated(Snapshots.of(habit)));
        return HabitView.of(habit);
    }

    @Transactional(readOnly = true)
    public HabitView get(UUID habitId) {
        return HabitView.of(requireOwn(habitId));
    }

    public HabitView update(UUID habitId, long expectedVersion, HabitCommand cmd) {
        Habit habit = requireOwn(habitId);
        ETags.verify(expectedVersion, habit.getVersion());
        habit.update(cmd.name(), cmd.targetValue(), cmd.period(), cmd.scheduleDays(), cmd.reminderTime(),
                requireType(habit.getActivityType()));
        if (cmd.status() == HabitStatus.PAUSED && habit.getStatus() == HabitStatus.ACTIVE) {
            habit.pause();
        } else if (cmd.status() == HabitStatus.ACTIVE && habit.getStatus() == HabitStatus.PAUSED) {
            habit.resume();
        }
        habits.flush();
        outbox.append(new HabitUpdated(Snapshots.of(habit)));
        return HabitView.of(habit);
    }

    /** DELETE archives the habit; the history it produced is kept. */
    public void archive(UUID habitId) {
        Habit habit = requireOwn(habitId);
        habit.archive();
        habits.flush();
        outbox.append(new HabitArchived(Snapshots.of(habit)));
    }

    /** The caller's habits with the uniform filters of Backend.md §8.1. */
    @Transactional(readOnly = true)
    public CursorPage<HabitView> list(List<String> activityTypes, List<HabitStatus> statuses, DateRange created,
                                      String q, PageQuery page) {
        UUID owner = CurrentUser.require().employeeId();
        Specification<Habit> filter = (root, query, cb) -> cb.equal(root.get("ownerId"), owner);
        if (activityTypes != null && !activityTypes.isEmpty()) {
            filter = filter.and((root, query, cb) -> root.get("activityType").in(activityTypes));
        }
        if (statuses != null && !statuses.isEmpty()) {
            filter = filter.and((root, query, cb) -> root.get("status").in(statuses));
        }
        if (created.from() != null) {
            var from = created.from().atStartOfDay().toInstant(ZoneOffset.UTC);
            filter = filter.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), from));
        }
        if (created.to() != null) {
            var to = created.to().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
            filter = filter.and((root, query, cb) -> cb.lessThan(root.get("createdAt"), to));
        }
        String text = TextQuery.normalize(q);
        if (text != null) {
            String pattern = TextQuery.likePattern(text);
            filter = filter.and((root, query, cb) -> cb.like(cb.lower(root.get("name")), pattern, '\\'));
        }
        return KeysetPaging.page(habits, filter, page, HabitView::of);
    }

    /** For the internal API used by event-tracking on a projection miss (P2.5). */
    @Transactional(readOnly = true)
    public HabitSnapshot snapshot(UUID habitId) {
        return habits.findById(habitId).map(Snapshots::of)
                .orElseThrow(() -> ResourceNotFoundException.of("Habit", habitId));
    }

    private Habit requireOwn(UUID habitId) {
        UUID owner = CurrentUser.require().employeeId();
        return habits.findByIdAndOwnerId(habitId, owner).orElseThrow(() -> ResourceNotFoundException.of("Habit", habitId));
    }

    private ActivityType requireType(String code) {
        return types.findByCode(code)
                .orElseThrow(() -> new InvalidRequestException("activityType", "Unknown activity type " + code));
    }

    /** Create/update input. {@code status} is only honoured on update (ACTIVE ↔ PAUSED). */
    public record HabitCommand(String name, String activityType, BigDecimal targetValue, HabitPeriod period,
                               Set<DayOfWeek> scheduleDays, LocalTime reminderTime, HabitStatus status) {
    }

    /** API view of a habit; {@code version} is the ETag. */
    public record HabitView(UUID id, String name, String activityType, String unit, BigDecimal targetValue,
                            HabitPeriod period, Set<DayOfWeek> scheduleDays, LocalTime reminderTime, String timezone,
                            HabitStatus status, long version) {
        static HabitView of(Habit h) {
            return new HabitView(h.getId(), h.getName(), h.getActivityType(), h.getUnit(), h.getTargetValue(),
                    h.getPeriod(), h.getScheduleDays(), h.getReminderTime(), h.getTimezone(), h.getStatus(),
                    h.getVersion());
        }
    }
}
