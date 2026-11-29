package com.teampulse.notification.application;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.events.IdentityEvents.EmployeeProfile;
import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.notification.domain.Recipient;
import com.teampulse.notification.domain.ReminderSchedule;
import com.teampulse.notification.infrastructure.persistence.RecipientRepository;
import com.teampulse.notification.infrastructure.persistence.ReminderScheduleRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Recipient, reminder-schedule and completion-marker projections (P6.1, P6.3) and the erasure step of
 * notification-service (ADR-030). All methods run inside the event handler's transaction.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ProjectionService {

    static final String SERVICE_NAME = "notification-service";

    private final RecipientRepository recipients;
    private final ReminderScheduleRepository schedules;
    private final JdbcClient jdbc;
    private final OutboxWriter outbox;

    public ProjectionService(RecipientRepository recipients, ReminderScheduleRepository schedules, JdbcClient jdbc,
                             OutboxWriter outbox) {
        this.recipients = recipients;
        this.schedules = schedules;
        this.jdbc = jdbc;
        this.outbox = outbox;
    }

    public void upsertRecipient(EmployeeProfile profile) {
        recipients.findById(profile.employeeId()).ifPresentOrElse(r -> r.apply(profile),
                () -> recipients.save(Recipient.from(profile)));
    }

    public void moveRecipient(UUID employeeId, String newHomePath) {
        recipients.findById(employeeId).ifPresent(r -> r.moveTo(newHomePath));
    }

    public void applyHabit(HabitSnapshot habit) {
        schedules.findById(habit.habitId()).ifPresentOrElse(s -> s.apply(habit),
                () -> schedules.save(ReminderSchedule.from(habit)));
    }

    /** "Done today" marker: a reminder is skipped when the habit was already logged (P6.3). */
    public void markCompleted(UUID habitId, LocalDate localDate) {
        jdbc.sql("""
                        INSERT INTO completion_marker (habit_id, local_date) VALUES (:habit, :day)
                        ON CONFLICT DO NOTHING""")
                .param("habit", habitId).param("day", localDate).update();
    }

    /** Deletes everything personal about a leaver and confirms to the erasure tracker. */
    public void erase(UUID employeeId) {
        jdbc.sql("""
                        DELETE FROM dispatch_job WHERE notification_id IN
                          (SELECT id FROM notification WHERE recipient_id = :e)""").param("e", employeeId).update();
        jdbc.sql("DELETE FROM notification WHERE recipient_id = :e").param("e", employeeId).update();
        jdbc.sql("""
                        DELETE FROM completion_marker WHERE habit_id IN
                          (SELECT id FROM reminder_schedule WHERE employee_id = :e)""").param("e", employeeId).update();
        jdbc.sql("DELETE FROM reminder_schedule WHERE employee_id = :e").param("e", employeeId).update();
        jdbc.sql("DELETE FROM notification_preference WHERE id = :e").param("e", employeeId).update();
        jdbc.sql("DELETE FROM recipient WHERE id = :e").param("e", employeeId).update();
        outbox.append(new ErasureCompleted(employeeId, SERVICE_NAME));
    }
}
