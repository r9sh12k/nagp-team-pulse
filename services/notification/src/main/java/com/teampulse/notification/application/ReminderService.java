package com.teampulse.notification.application;

import com.teampulse.notification.domain.NotificationType;
import com.teampulse.notification.domain.TimeRules;
import com.teampulse.persistence.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Habit reminders on the 15-minute Scheduler tick (P6.3, ADR-021): finds reminders due in the slot by
 * local time, skips habits already done today, and creates at most one reminder per (habit, local date)
 * through the notification reference key — so a tick delivered twice sends one reminder.
 */
@Service
public class ReminderService {

    private static final Logger log = LoggerFactory.getLogger(ReminderService.class);

    private final JdbcClient jdbc;
    private final NotificationService notifications;
    private final TransactionTemplate perReminderTx;

    public ReminderService(JdbcClient jdbc, NotificationService notifications, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.perReminderTx = new TransactionTemplate(txManager);
        this.perReminderTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Processes the slot containing {@code scheduledTime} across all tenants. */
    public int onTick(Instant scheduledTime) {
        Instant slotStart = slotStart(scheduledTime);
        // Candidate filter in SQL (local wall-clock time inside the slot); exact DST-safe check in Java below.
        List<Candidate> candidates = jdbc.sql("""
                        SELECT s.id, s.org_id, s.employee_id, s.activity_type, s.reminder_time, s.timezone
                        FROM reminder_schedule s
                        WHERE s.active
                          AND s.reminder_time >= (CAST(:slotStart AS timestamptz) AT TIME ZONE s.timezone)::time
                          AND s.reminder_time <  (CAST(:slotEnd AS timestamptz) AT TIME ZONE s.timezone)::time""")
                .param("slotStart", Timestamp.from(slotStart))
                .param("slotEnd", Timestamp.from(slotStart.plus(TimeRules.SLOT)))
                .query((rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, LocalTime.class), rs.getString(6)))
                .list();

        int sent = 0;
        for (Candidate c : candidates) {
            Optional<LocalDate> day = TimeRules.reminderDue(c.reminderTime(), ZoneId.of(c.timezone()), slotStart);
            if (day.isEmpty() || doneOn(c.habitId(), day.get())) {
                continue;
            }
            try {
                Boolean created = TenantContext.callInTenant(c.orgId(), () -> perReminderTx.execute(status ->
                        notifications.notify(c.employeeId(), NotificationType.REMINDER,
                                "reminder:" + c.habitId() + ":" + day.get(), Map.of("activity", c.activityType()))));
                if (Boolean.TRUE.equals(created)) {
                    sent++;
                }
            } catch (RuntimeException ex) {
                log.warn("Reminder for one habit failed; it will not block the others", ex);
            }
        }
        log.info("Reminder slot {}: {} candidates, {} reminders created", slotStart, candidates.size(), sent);
        return sent;
    }

    private boolean doneOn(UUID habitId, LocalDate day) {
        return jdbc.sql("SELECT count(*) FROM completion_marker WHERE habit_id = :h AND local_date = :d")
                .param("h", habitId).param("d", day).query(Integer.class).single() > 0;
    }

    /** Aligns a tick to its 15-minute slot (ticks may be delivered a little late). */
    static Instant slotStart(Instant tick) {
        long slotSeconds = TimeRules.SLOT.toSeconds();
        long epoch = tick.truncatedTo(ChronoUnit.SECONDS).getEpochSecond();
        return Instant.ofEpochSecond(epoch - Math.floorMod(epoch, slotSeconds));
    }

    private record Candidate(UUID habitId, UUID orgId, UUID employeeId, String activityType, LocalTime reminderTime,
                             String timezone) {
    }
}
