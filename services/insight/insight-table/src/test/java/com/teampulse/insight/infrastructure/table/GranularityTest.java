package com.teampulse.insight.infrastructure.table;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class GranularityTest {

    @Test
    void labelsPeriods() {
        LocalDate day = LocalDate.of(2026, 11, 25);

        assertThat(Granularity.DAY.label(day)).isEqualTo("2026-11-25");
        assertThat(Granularity.WEEK.label(day)).isEqualTo("2026-W48");
        assertThat(Granularity.MONTH.label(day)).isEqualTo("2026-11");
    }

    @Test
    void isoWeekYearDiffersFromCalendarYearAtTheBoundary() {
        assertThat(Granularity.WEEK.label(LocalDate.of(2027, 1, 1))).isEqualTo("2026-W53");
    }

    @Test
    void listsOverlappingPeriods() {
        assertThat(Granularity.MONTH.labelsBetween(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 12, 2)))
                .containsExactly("2026-10", "2026-11", "2026-12");
        assertThat(Granularity.WEEK.labelsBetween(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 1)))
                .containsExactly("2026-W48", "2026-W49");
        assertThat(Granularity.DAY.labelsBetween(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 1))).hasSize(3);
    }

    @org.junit.jupiter.api.Test
    void recognisesOnlyItsOwnPeriodLabels() {
        org.assertj.core.api.Assertions.assertThat(Granularity.DAY.isLabel("2026-11-28")).isTrue();
        org.assertj.core.api.Assertions.assertThat(Granularity.DAY.isLabel("2026-02-30")).isFalse();
        org.assertj.core.api.Assertions.assertThat(Granularity.WEEK.isLabel("2026-W48")).isTrue();
        org.assertj.core.api.Assertions.assertThat(Granularity.WEEK.isLabel("2020-W53")).isTrue();
        org.assertj.core.api.Assertions.assertThat(Granularity.WEEK.isLabel("2026-W60")).isFalse();
        org.assertj.core.api.Assertions.assertThat(Granularity.WEEK.isLabel("2026-W8")).isFalse();
        org.assertj.core.api.Assertions.assertThat(Granularity.MONTH.isLabel("2026-11")).isTrue();
        org.assertj.core.api.Assertions.assertThat(Granularity.MONTH.isLabel("2026-11-28")).isFalse();
        org.assertj.core.api.Assertions.assertThat(Granularity.MONTH.isLabel("banana")).isFalse();
        org.assertj.core.api.Assertions.assertThat(Granularity.DAY.isLabel(null)).isFalse();
    }
}
