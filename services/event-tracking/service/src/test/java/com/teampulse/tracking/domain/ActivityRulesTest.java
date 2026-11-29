package com.teampulse.tracking.domain;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Plausibility rules of P3.2. */
class ActivityRulesTest {

    private static final Instant NOW = Instant.parse("2026-11-25T08:00:00Z");
    private static final BigDecimal PER_EVENT = new BigDecimal("50000");
    private static final BigDecimal PER_DAY = new BigDecimal("100000");

    @Test
    void acceptsAPlausibleActivity() {
        assertThatCode(() -> ActivityRules.validateQuantity(new BigDecimal("8200"), PER_EVENT, BigDecimal.ZERO, PER_DAY))
                .doesNotThrowAnyException();
        assertThatCode(() -> ActivityRules.validateOccurredAt(NOW.minus(Duration.ofDays(6)), NOW))
                .doesNotThrowAnyException();
    }

    @Test
    void enforcesPerEventAndDailyBounds() {
        assertThatThrownBy(() -> ActivityRules.validateQuantity(new BigDecimal("50001"), PER_EVENT, BigDecimal.ZERO, PER_DAY))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> ActivityRules.validateQuantity(new BigDecimal("10"), PER_EVENT, new BigDecimal("99995"), PER_DAY))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("daily maximum");
        assertThatThrownBy(() -> ActivityRules.validateQuantity(BigDecimal.ZERO, PER_EVENT, BigDecimal.ZERO, PER_DAY))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void rejectsFutureAndTooOldActivities() {
        assertThatThrownBy(() -> ActivityRules.validateOccurredAt(NOW.plus(Duration.ofMinutes(10)), NOW))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> ActivityRules.validateOccurredAt(NOW.minus(Duration.ofDays(8)), NOW))
                .isInstanceOf(InvalidRequestException.class);
        assertThatCode(() -> ActivityRules.validateOccurredAt(NOW.plus(Duration.ofMinutes(4)), NOW))
                .as("small clock skew is tolerated").doesNotThrowAnyException();
    }

    @Test
    void localDateFollowsTheEmployeesTimezone() {
        Instant lateEvening = Instant.parse("2026-11-25T20:00:00Z");

        assertThat(ActivityRules.localDate(lateEvening, ZoneId.of("Asia/Kolkata"))).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(ActivityRules.localDate(lateEvening, ZoneId.of("Europe/Berlin"))).isEqualTo(LocalDate.of(2026, 11, 25));
    }
}
