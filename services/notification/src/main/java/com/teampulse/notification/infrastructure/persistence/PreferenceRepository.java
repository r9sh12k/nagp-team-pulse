package com.teampulse.notification.infrastructure.persistence;

import com.teampulse.notification.domain.NotificationPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PreferenceRepository extends JpaRepository<NotificationPreference, UUID> {
}
