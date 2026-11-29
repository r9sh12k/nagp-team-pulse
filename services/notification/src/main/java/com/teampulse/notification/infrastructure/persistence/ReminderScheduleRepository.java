package com.teampulse.notification.infrastructure.persistence;

import com.teampulse.notification.domain.ReminderSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReminderScheduleRepository extends JpaRepository<ReminderSchedule, UUID> {
}
