package com.teampulse.notification.domain;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Preferences and template snapshots (P6.1, P6.2). */
class NotificationDomainTest {

    @Test
    void emailPreferencesHonourGlobalSwitchAndPerTypeOptOuts() {
        NotificationPreference preference = NotificationPreference.defaultsFor(UUID.randomUUID());
        assertThat(preference.wantsEmail(NotificationType.REMINDER)).as("default on").isTrue();

        preference.update(true, LocalTime.of(22, 0), LocalTime.of(7, 0), Set.of(NotificationType.REMINDER));
        assertThat(preference.wantsEmail(NotificationType.REMINDER)).isFalse();
        assertThat(preference.wantsEmail(NotificationType.BADGE_AWARDED)).isTrue();

        preference.update(false, null, null, Set.of());
        assertThat(preference.wantsEmail(NotificationType.BADGE_AWARDED)).isFalse();
    }

    @Test
    void quietHoursNeedBothEndsAndANonEmptyWindow() {
        NotificationPreference p = NotificationPreference.defaultsFor(UUID.randomUUID());

        assertThatThrownBy(() -> p.update(true, LocalTime.of(22, 0), null, Set.of()))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> p.update(true, LocalTime.of(22, 0), LocalTime.of(22, 0), Set.of()))
                .isInstanceOf(InvalidRequestException.class);
        p.update(true, null, null, Set.of());
        p.update(true, LocalTime.of(22, 0), LocalTime.of(7, 0), Set.of());
        assertThat(p.getQuietEnd()).isEqualTo(LocalTime.of(7, 0));
    }

    @Test
    void templatesRenderReadableMessages() {
        assertThat(Templates.render(NotificationType.BADGE_AWARDED, Map.of("badge", "Week Warrior")))
                .isEqualTo(new Templates.Message("New badge: Week Warrior",
                        "Congratulations, you earned the \"Week Warrior\" badge."));
        assertThat(Templates.render(NotificationType.REMINDER, Map.of("activity", "STEPS")).title())
                .isEqualTo("Time for your steps habit");
    }
}
