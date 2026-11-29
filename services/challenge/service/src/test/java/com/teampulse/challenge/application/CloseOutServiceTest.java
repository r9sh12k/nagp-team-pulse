package com.teampulse.challenge.application;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** P4.6: a challenge closes only after its last day ended everywhere, plus 24 h grace for late events. */
class CloseOutServiceTest {

    @Test
    void closesAfterTheLastDayEndedInUtcMinus12PlusGrace() {
        // Dec 31 ends in UTC-12 at Jan 1 12:00Z; plus 24 h grace -> Jan 2 12:00Z.
        assertThat(CloseOutService.closeAt(LocalDate.of(2026, 12, 31))).isEqualTo(Instant.parse("2027-01-02T12:00:00Z"));
    }
}
